package com.supermart.crm;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Controller
public class CrmController {
    private final JdbcTemplate db;
    private static final DateTimeFormatter RECEIPT_TIME = DateTimeFormatter.ofPattern("yyMMddHHmmss");

    public CrmController(JdbcTemplate db) { this.db = db; }

    @GetMapping("/")
    public String dashboard(Model model, Authentication auth) {
        if(auth==null||auth.getAuthorities().stream().noneMatch(a->a.getAuthority().equals("ROLE_OWNER")))return "redirect:/shop";
        LocalDate today = LocalDate.now();
        model.addAttribute("active", "dashboard");
        model.addAttribute("today", today);
        model.addAttribute("salesToday", amount("SELECT COALESCE(SUM(total),0) FROM sales WHERE CAST(created_at AS DATE)=?", today));
        model.addAttribute("ordersToday", count("SELECT COUNT(*) FROM sales WHERE CAST(created_at AS DATE)=?", today));
        BigDecimal gross = amount("SELECT COALESCE(SUM(subtotal-discount-cost_total),0) FROM sales WHERE CAST(created_at AS DATE)=?", today);
        BigDecimal spent = amount("SELECT COALESCE(SUM(amount),0) FROM expenses WHERE expense_date=?", today);
        model.addAttribute("profitToday", gross.subtract(spent));
        model.addAttribute("lowStockCount", count("SELECT COUNT(*) FROM products WHERE active=TRUE AND stock<=reorder_level"));
        model.addAttribute("inventoryValue", amount("SELECT COALESCE(SUM(stock*cost_price),0) FROM products WHERE active=TRUE"));
        model.addAttribute("recentSales", db.queryForList("SELECT receipt_no AS receipt, COALESCE(customer_name,'Walk-in') AS customer, total, payment_method AS payment, created_at AS created FROM sales ORDER BY id DESC LIMIT 6"));
        model.addAttribute("lowStock", db.queryForList("SELECT id,sku,name,category,stock,reorder_level AS reorderLevel,unit,image_url AS imageUrl FROM products WHERE active=TRUE AND stock<=reorder_level ORDER BY stock ASC LIMIT 5"));
        model.addAttribute("chart", weekSales());
        return "dashboard";
    }

    @GetMapping("/products")
    public String products(@RequestParam(required=false) String q, Model model) {
        String search = q == null ? "" : q.trim();
        model.addAttribute("active", "products"); model.addAttribute("q", search);
        model.addAttribute("products", db.queryForList("SELECT id,sku,name,category,unit,cost_price AS costPrice,sell_price AS sellPrice,stock,reorder_level AS reorderLevel,active,image_url AS imageUrl FROM products WHERE active=TRUE AND (LOWER(name) LIKE ? OR LOWER(sku) LIKE ? OR LOWER(category) LIKE ?) ORDER BY name", "%"+search.toLowerCase()+"%", "%"+search.toLowerCase()+"%", "%"+search.toLowerCase()+"%"));
        model.addAttribute("categoryCount", count("SELECT COUNT(DISTINCT category) FROM products WHERE active=TRUE"));
        return "products";
    }

    @PostMapping("/products")
    public String createProduct(@RequestParam String sku, @RequestParam String name, @RequestParam String category,
                                @RequestParam(defaultValue="each") String unit, @RequestParam BigDecimal costPrice,
                                @RequestParam BigDecimal sellPrice, @RequestParam(defaultValue="0") int stock,
                                @RequestParam(defaultValue="5") int reorderLevel, RedirectAttributes flash) {
        try {
            if (sku.isBlank() || name.isBlank() || category.isBlank() || costPrice.signum()<0 || sellPrice.signum()<0 || stock<0 || reorderLevel<0) throw new IllegalArgumentException("Enter valid product details.");
            db.update("INSERT INTO products(sku,name,category,unit,cost_price,sell_price,stock,reorder_level) VALUES(?,?,?,?,?,?,?,?)", sku.trim().toUpperCase(), name.trim(), category.trim(), unit.trim(), costPrice, sellPrice, stock, reorderLevel);
            flash.addFlashAttribute("success", "Product added to your catalog.");
        } catch (Exception e) { flash.addFlashAttribute("error", e.getMessage().contains("unique") ? "That SKU is already in use." : e.getMessage()); }
        return "redirect:/products";
    }

    @PostMapping("/products/{id}/stock")
    @Transactional
    public String adjustStock(@PathVariable long id, @RequestParam int delta, @RequestParam String reason, RedirectAttributes flash) {
        try {
            if (delta == 0 || reason.isBlank()) throw new IllegalArgumentException("Enter a non-zero adjustment and a reason.");
            int changed = db.update("UPDATE products SET stock=stock+? WHERE id=? AND stock+?>=0", delta, id, delta);
            if (changed == 0) throw new IllegalArgumentException("Stock cannot go below zero.");
            db.update("INSERT INTO stock_movements(product_id,delta,reason) VALUES(?,?,?)", id, delta, reason.trim());
            flash.addFlashAttribute("success", "Stock updated.");
        } catch (Exception e) { flash.addFlashAttribute("error", e.getMessage()); }
        return "redirect:/products";
    }

    @GetMapping("/sales")
    public String sales(Model model) {
        model.addAttribute("active", "sales");
        model.addAttribute("sales", db.queryForList("SELECT s.id,s.receipt_no AS receipt,COALESCE(s.customer_name,'Walk-in') AS customer,s.subtotal,s.discount,s.tax,s.total,s.payment_method AS payment,s.created_at AS created,COALESCE(SUM(i.quantity),0) AS units FROM sales s LEFT JOIN sale_items i ON i.sale_id=s.id GROUP BY s.id,s.receipt_no,s.customer_name,s.subtotal,s.discount,s.tax,s.total,s.payment_method,s.created_at ORDER BY s.id DESC LIMIT 100"));
        model.addAttribute("products", db.queryForList("SELECT id,sku,name,category,unit,sell_price AS price,stock,image_url AS imageUrl FROM products WHERE active=TRUE ORDER BY name"));
        model.addAttribute("customers", db.queryForList("SELECT id,name,phone FROM customers ORDER BY name"));
        return "sales";
    }

    public record CartLine(long productId, int quantity) {}
    public record SaleRequest(List<CartLine> items, Long customerId, BigDecimal discount, BigDecimal tax, String paymentMethod) {}
    public record SaleResponse(String receipt, BigDecimal subtotal, BigDecimal total) {}

    @PostMapping("/api/sales")
    @ResponseBody
    @Transactional
    public ResponseEntity<?> checkout(@RequestBody SaleRequest request) {
        if (request.items()==null || request.items().isEmpty()) return ResponseEntity.badRequest().body(Map.of("error","Add at least one item."));
        String payment = request.paymentMethod()==null ? "Cash" : request.paymentMethod();
        if (!Set.of("Cash","Card","UPI","Other").contains(payment)) return ResponseEntity.badRequest().body(Map.of("error","Select a valid payment method."));
        BigDecimal discount = request.discount()==null ? BigDecimal.ZERO : request.discount();
        BigDecimal tax = request.tax()==null ? BigDecimal.ZERO : request.tax();
        if (discount.signum()<0 || tax.signum()<0) return ResponseEntity.badRequest().body(Map.of("error","Discount and tax cannot be negative."));
        try {
            record Item(long id, String sku, String name, BigDecimal cost, BigDecimal price, int stock, int qty) {}
            Map<Long,Integer> quantities = new LinkedHashMap<>();
            for (CartLine line : request.items()) {
                if (line==null || line.quantity()<=0) throw new IllegalArgumentException("Quantity must be greater than zero.");
                try { quantities.merge(line.productId(),line.quantity(),Math::addExact); }
                catch (ArithmeticException e) { throw new IllegalArgumentException("Requested quantity is too large."); }
            }
            List<Item> items = new ArrayList<>(); BigDecimal subtotal=BigDecimal.ZERO, costTotal=BigDecimal.ZERO;
            for (Map.Entry<Long,Integer> requested : quantities.entrySet()) {
                int quantity=requested.getValue();
                List<Item> found = db.query("SELECT id,sku,name,cost_price,sell_price,stock FROM products WHERE id=? AND active=TRUE FOR UPDATE", (rs,n)->new Item(rs.getLong("id"),rs.getString("sku"),rs.getString("name"),rs.getBigDecimal("cost_price"),rs.getBigDecimal("sell_price"),rs.getInt("stock"),quantity), requested.getKey());
                if(found.isEmpty()) throw new IllegalArgumentException("A selected product is no longer available.");
                Item item=found.getFirst();
                if(item.stock()<item.qty()) throw new IllegalArgumentException(item.name()+" has only "+item.stock()+" in stock.");
                items.add(item); subtotal=subtotal.add(item.price().multiply(BigDecimal.valueOf(item.qty()))); costTotal=costTotal.add(item.cost().multiply(BigDecimal.valueOf(item.qty())));
            }
            if(discount.compareTo(subtotal)>0) throw new IllegalArgumentException("Discount cannot exceed the subtotal.");
            BigDecimal total=subtotal.subtract(discount).add(tax).setScale(2,RoundingMode.HALF_UP);
            String customerName=null; Long customerId=request.customerId();
            if(customerId!=null) { List<String> names=db.query("SELECT name FROM customers WHERE id=?",(rs,n)->rs.getString(1),customerId); if(names.isEmpty()) throw new IllegalArgumentException("Customer not found."); customerName=names.getFirst(); }
            String receipt="SM-"+LocalDateTime.now().format(RECEIPT_TIME)+"-"+UUID.randomUUID().toString().substring(0,4).toUpperCase();
            db.update("INSERT INTO sales(receipt_no,customer_id,customer_name,subtotal,discount,tax,total,cost_total,payment_method) VALUES(?,?,?,?,?,?,?,?,?)",receipt,customerId,customerName,subtotal,discount,tax,total,costTotal,payment);
            Long saleId=db.queryForObject("SELECT id FROM sales WHERE receipt_no=?",Long.class,receipt);
            for(Item item:items) {
                db.update("INSERT INTO sale_items(sale_id,product_id,product_name,sku,quantity,unit_price,cost_price,line_total) VALUES(?,?,?,?,?,?,?,?)",saleId,item.id(),item.name(),item.sku(),item.qty(),item.price(),item.cost(),item.price().multiply(BigDecimal.valueOf(item.qty())));
                db.update("UPDATE products SET stock=stock-? WHERE id=?",item.qty(),item.id());
                db.update("INSERT INTO stock_movements(product_id,delta,reason) VALUES(?,?,?)",item.id(),-item.qty(),"Sale "+receipt);
            }
            if(customerId!=null) db.update("UPDATE customers SET loyalty_points=loyalty_points+? WHERE id=?",total.divideToIntegralValue(BigDecimal.TEN).intValue(),customerId);
            return ResponseEntity.ok(new SaleResponse(receipt,subtotal,total));
        } catch (IllegalArgumentException e) { return ResponseEntity.badRequest().body(Map.of("error",e.getMessage())); }
    }

    @GetMapping("/customers")
    public String customers(Model model) { model.addAttribute("active","customers"); model.addAttribute("customers",db.queryForList("SELECT c.id,c.name,c.phone,c.email,c.loyalty_points AS points,c.created_at AS joined,COUNT(s.id) AS visits,COALESCE(SUM(s.total),0) AS spend FROM customers c LEFT JOIN sales s ON s.customer_id=c.id GROUP BY c.id ORDER BY c.id DESC")); return "customers"; }

    @PostMapping("/customers")
    public String addCustomer(@RequestParam String name,@RequestParam(required=false) String phone,@RequestParam(required=false) String email,RedirectAttributes flash) {
        if(name.isBlank()) flash.addFlashAttribute("error","Customer name is required.");
        else {db.update("INSERT INTO customers(name,phone,email) VALUES(?,?,?)",name.trim(),blankNull(phone),blankNull(email)); flash.addFlashAttribute("success","Customer added.");}
        return "redirect:/customers";
    }

    @GetMapping("/suppliers")
    public String suppliers(Model model) { model.addAttribute("active","suppliers"); model.addAttribute("suppliers",db.queryForList("SELECT id,name,contact_name AS contact,phone,email,notes,created_at AS added FROM suppliers ORDER BY name")); return "suppliers"; }

    @PostMapping("/suppliers")
    public String addSupplier(@RequestParam String name,@RequestParam(required=false) String contact,@RequestParam(required=false) String phone,@RequestParam(required=false) String email,@RequestParam(required=false) String notes,RedirectAttributes flash) {
        if(name.isBlank()) flash.addFlashAttribute("error","Supplier name is required.");
        else {db.update("INSERT INTO suppliers(name,contact_name,phone,email,notes) VALUES(?,?,?,?,?)",name.trim(),blankNull(contact),blankNull(phone),blankNull(email),blankNull(notes)); flash.addFlashAttribute("success","Supplier added.");}
        return "redirect:/suppliers";
    }

    @GetMapping("/expenses")
    public String expenses(Model model) { model.addAttribute("active","expenses"); model.addAttribute("expenses",db.queryForList("SELECT id,category,description,amount,expense_date AS date FROM expenses ORDER BY expense_date DESC,id DESC LIMIT 200")); model.addAttribute("monthSpend",amount("SELECT COALESCE(SUM(amount),0) FROM expenses WHERE MONTH(expense_date)=MONTH(CURRENT_DATE) AND YEAR(expense_date)=YEAR(CURRENT_DATE)")); return "expenses"; }

    @PostMapping("/expenses")
    public String addExpense(@RequestParam String category,@RequestParam String description,@RequestParam BigDecimal amount,@RequestParam LocalDate expenseDate,RedirectAttributes flash) {
        if(category.isBlank()||description.isBlank()||amount.signum()<=0) flash.addFlashAttribute("error","Enter an expense category, description, and amount greater than zero.");
        else {db.update("INSERT INTO expenses(category,description,amount,expense_date) VALUES(?,?,?,?)",category.trim(),description.trim(),amount,expenseDate); flash.addFlashAttribute("success","Expense recorded.");}
        return "redirect:/expenses";
    }

    @GetMapping("/reports")
    public String reports(Model model,@RequestParam(defaultValue="month") String period) {
        String filter=switch(period){case "today"->"CAST(created_at AS DATE)=CURRENT_DATE";case "week"->"created_at>=DATEADD('DAY',-7,CURRENT_TIMESTAMP)";default->"YEAR(created_at)=YEAR(CURRENT_DATE) AND MONTH(created_at)=MONTH(CURRENT_DATE)";};
        model.addAttribute("active","reports"); model.addAttribute("period",period);
        model.addAttribute("salesTotal",amount("SELECT COALESCE(SUM(total),0) FROM sales WHERE "+filter));
        model.addAttribute("grossProfit",amount("SELECT COALESCE(SUM(subtotal-discount-cost_total),0) FROM sales WHERE "+filter));
        model.addAttribute("expenseTotal",amount("SELECT COALESCE(SUM(amount),0) FROM expenses WHERE expense_date BETWEEN DATEADD('DAY',-30,CURRENT_DATE) AND CURRENT_DATE"));
        model.addAttribute("transactions",count("SELECT COUNT(*) FROM sales WHERE "+filter));
        model.addAttribute("topProducts",db.queryForList("SELECT i.product_name AS name,SUM(i.quantity) AS units,SUM(i.line_total) AS revenue FROM sale_items i JOIN sales s ON s.id=i.sale_id WHERE "+filter.replace("created_at","s.created_at")+" GROUP BY i.product_id,i.product_name ORDER BY units DESC LIMIT 8"));
        model.addAttribute("daily",db.queryForList("SELECT CAST(created_at AS DATE) AS calendar_day, SUM(total) AS revenue FROM sales WHERE "+filter+" GROUP BY CAST(created_at AS DATE) ORDER BY calendar_day DESC LIMIT 14"));
        model.addAttribute("paymentMix",db.queryForList("SELECT payment_method AS method,COUNT(*) AS count,SUM(total) AS total FROM sales WHERE "+filter+" GROUP BY payment_method ORDER BY total DESC"));
        return "reports";
    }

    @GetMapping("/api/products") @ResponseBody
    public List<Map<String,Object>> productSearch(@RequestParam(required=false) String q) {
        String term=q==null?"":q.trim().toLowerCase();
        return db.queryForList("SELECT id,sku,name,category,unit,sell_price AS price,stock,image_url AS imageUrl FROM products WHERE active=TRUE AND (LOWER(name) LIKE ? OR LOWER(sku) LIKE ?) ORDER BY name LIMIT 30","%"+term+"%","%"+term+"%");
    }

    private BigDecimal amount(String sql,Object...args){BigDecimal result=db.queryForObject(sql,BigDecimal.class,args);return result==null?BigDecimal.ZERO:result;}
    private long count(String sql,Object...args){Long result=db.queryForObject(sql,Long.class,args);return result==null?0:result;}
    private String blankNull(String s){return s==null||s.isBlank()?null:s.trim();}
    private List<Map<String,Object>> weekSales(){
        List<Map<String,Object>> days=db.queryForList("SELECT CAST(d.calendar_day AS DATE) AS calendar_day,COALESCE(SUM(s.total),0) AS total FROM (SELECT DATEADD('DAY',-6+X,CURRENT_DATE) AS calendar_day FROM SYSTEM_RANGE(0,6)) d LEFT JOIN sales s ON CAST(s.created_at AS DATE)=CAST(d.calendar_day AS DATE) GROUP BY d.calendar_day ORDER BY d.calendar_day");
        double max=days.stream().mapToDouble(day->((Number)day.get("total")).doubleValue()).max().orElse(0);
        for(Map<String,Object> day:days){double value=((Number)day.get("total")).doubleValue();day.put("height",max==0?4:Math.max(4,Math.round(value/max*100)));}
        return days;
    }
}

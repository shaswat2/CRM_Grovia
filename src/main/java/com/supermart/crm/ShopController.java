package com.supermart.crm;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Controller
public class ShopController {
    private final JdbcTemplate db;
    private final BigDecimal storeLat,storeLng;
    private final String mapsKey,storeName,city;
    private static final DateTimeFormatter ORDER_TIME=DateTimeFormatter.ofPattern("yyMMddHHmmss");
    public ShopController(JdbcTemplate db,@Value("${grovia.store.latitude}") BigDecimal storeLat,
                          @Value("${grovia.store.longitude}") BigDecimal storeLng,
                          @Value("${grovia.maps.api-key:}") String mapsKey,
                          @Value("${grovia.store.name}") String storeName,@Value("${grovia.store.city}") String city){
        this.db=db;this.storeLat=storeLat;this.storeLng=storeLng;this.mapsKey=mapsKey;this.storeName=storeName;this.city=city;
    }

    @GetMapping("/shop")
    public String shop(Model model,Authentication auth){
        model.addAttribute("products",db.queryForList("SELECT id,sku,name,category,unit,sell_price AS price,stock,image_url AS imageUrl FROM products WHERE active=TRUE AND stock>0 ORDER BY category,name"));
        model.addAttribute("categories",db.query("SELECT DISTINCT category FROM products WHERE active=TRUE AND stock>0 ORDER BY category",(rs,n)->rs.getString(1)));
        boolean customer=auth!=null&&auth.getAuthorities().stream().anyMatch(a->a.getAuthority().equals("ROLE_CUSTOMER"));
        model.addAttribute("signedIn",customer);
        model.addAttribute("customerName",customer?customerName(auth.getName()):"");
        model.addAttribute("storeName",storeName);model.addAttribute("city",city);
        return "shop";
    }

    public record OrderLine(long productId,int quantity){}
    public record OrderRequest(List<OrderLine> items,String address,String note,String paymentMethod,Double latitude,Double longitude){}
    public record OrderCreated(String orderNo,BigDecimal total,long id){}

    @PostMapping("/api/shop/orders") @ResponseBody @Transactional
    public ResponseEntity<?> placeOrder(@RequestBody OrderRequest request,Authentication auth){
        if(request.items()==null||request.items().isEmpty())return ResponseEntity.badRequest().body(Map.of("error","Add at least one item."));
        if(request.address()==null||request.address().trim().length()<10)return ResponseEntity.badRequest().body(Map.of("error","Enter a full delivery address."));
        if(request.latitude()!=null&&(request.latitude()<-90||request.latitude()>90)||request.longitude()!=null&&(request.longitude()<-180||request.longitude()>180))return ResponseEntity.badRequest().body(Map.of("error","Invalid delivery coordinates."));
        String payment=request.paymentMethod()==null?"Cash on delivery":request.paymentMethod();
        if(!payment.equals("Cash on delivery"))return ResponseEntity.badRequest().body(Map.of("error","Online payments are not configured yet. Choose cash on delivery."));
        Long customerId=db.query("SELECT customer_id FROM app_users WHERE email=?",rs->rs.next()?rs.getLong(1):null,auth.getName());
        if(customerId==null)return ResponseEntity.badRequest().body(Map.of("error","Your customer profile is missing. Please contact the store."));
        try{
            Map<Long,Integer> quantities=new LinkedHashMap<>();
            for(OrderLine line:request.items()){
                if(line==null||line.quantity()<1)throw new IllegalArgumentException("Each quantity must be at least one.");
                quantities.merge(line.productId(),line.quantity(),Math::addExact);
            }
            record Product(long id,String sku,String name,BigDecimal price,int stock,int qty){}
            List<Product> products=new ArrayList<>();BigDecimal subtotal=BigDecimal.ZERO;
            for(var entry:quantities.entrySet()){
                int qty=entry.getValue();
                List<Product> found=db.query("SELECT id,sku,name,sell_price,stock FROM products WHERE id=? AND active=TRUE FOR UPDATE",(rs,n)->new Product(rs.getLong("id"),rs.getString("sku"),rs.getString("name"),rs.getBigDecimal("sell_price"),rs.getInt("stock"),qty),entry.getKey());
                if(found.isEmpty())throw new IllegalArgumentException("A selected product is no longer available.");
                Product p=found.getFirst();if(p.stock()<qty)throw new IllegalArgumentException(p.name()+" has only "+p.stock()+" in stock.");
                products.add(p);subtotal=subtotal.add(p.price().multiply(BigDecimal.valueOf(qty)));
            }
            BigDecimal fee=subtotal.compareTo(new BigDecimal("499"))>=0?BigDecimal.ZERO:new BigDecimal("30");
            BigDecimal total=subtotal.add(fee).setScale(2,RoundingMode.HALF_UP);
            String orderNo="GV-"+LocalDateTime.now().format(ORDER_TIME)+"-"+UUID.randomUUID().toString().substring(0,4).toUpperCase(Locale.ROOT);
            db.update("INSERT INTO customer_orders(order_no,customer_id,subtotal,delivery_fee,total,payment_method,status,delivery_address,destination_latitude,destination_longitude,customer_note) VALUES(?,?,?,?,?,?,?,?,?,?,?)",orderNo,customerId,subtotal,fee,total,payment,"PLACED",request.address().trim(),request.latitude(),request.longitude(),blankNull(request.note()));
            Long orderId=db.queryForObject("SELECT id FROM customer_orders WHERE order_no=?",Long.class,orderNo);
            for(Product p:products){
                db.update("INSERT INTO customer_order_items(order_id,product_id,product_name,sku,quantity,unit_price,line_total) VALUES(?,?,?,?,?,?,?)",orderId,p.id(),p.name(),p.sku(),p.qty(),p.price(),p.price().multiply(BigDecimal.valueOf(p.qty())));
                db.update("UPDATE products SET stock=stock-? WHERE id=?",p.qty(),p.id());
                db.update("INSERT INTO stock_movements(product_id,delta,reason) VALUES(?,?,?)",p.id(),-p.qty(),"Home delivery "+orderNo);
            }
            db.update("INSERT INTO deliveries(order_id,status,latitude,longitude,eta_minutes) VALUES(?,?,?,?,?)",orderId,"PREPARING",storeLat,storeLng,45);
            return ResponseEntity.ok(new OrderCreated(orderNo,total,orderId));
        }catch(IllegalArgumentException|ArithmeticException e){return ResponseEntity.badRequest().body(Map.of("error",e.getMessage()==null?"Check the items and try again.":e.getMessage()));}
    }

    @GetMapping("/my-orders")
    public String orders(Model model,Authentication auth){long customerId=customerId(auth.getName());model.addAttribute("orders",db.queryForList("SELECT o.id,o.order_no AS orderNo,o.total,o.status,o.created_at AS created,d.eta_minutes AS eta,(SELECT COUNT(*) FROM customer_order_items i WHERE i.order_id=o.id) AS items,EXISTS(SELECT 1 FROM customer_feedback f WHERE f.order_id=o.id) AS hasFeedback FROM customer_orders o LEFT JOIN deliveries d ON d.order_id=o.id WHERE o.customer_id=? ORDER BY o.id DESC",customerId));return "my-orders";}

    @GetMapping("/track/{orderNo}")
    public String track(@PathVariable String orderNo,Authentication auth,Model model){
        long customerId=customerId(auth.getName());
        var rows=db.queryForList("SELECT o.id,o.order_no AS orderNo,o.status AS orderStatus,o.total,o.delivery_address AS address,o.destination_latitude AS destinationLat,o.destination_longitude AS destinationLng,o.created_at AS created,d.id AS deliveryId,d.status AS deliveryStatus,d.latitude,d.longitude,d.eta_minutes AS eta,d.updated_at AS updated FROM customer_orders o JOIN deliveries d ON d.order_id=o.id WHERE o.order_no=? AND o.customer_id=?",orderNo,customerId);
        if(rows.isEmpty())return "redirect:/my-orders";
        model.addAttribute("order",rows.getFirst());model.addAttribute("items",db.queryForList("SELECT product_name AS name,quantity,unit_price AS price,line_total AS total FROM customer_order_items WHERE order_id=?",rows.getFirst().get("id")));
        model.addAttribute("mapsKey",mapsKey);model.addAttribute("storeLat",storeLat);model.addAttribute("storeLng",storeLng);model.addAttribute("storeName",storeName);model.addAttribute("city",city);
        return "tracking";
    }

    @GetMapping("/api/orders/{orderNo}/tracking") @ResponseBody
    public ResponseEntity<?> tracking(@PathVariable String orderNo,Authentication auth){
        long customerId=customerId(auth.getName());var rows=db.queryForList("SELECT o.order_no AS orderNo,o.status AS orderStatus,d.status,d.latitude,d.longitude,o.destination_latitude AS destinationLat,o.destination_longitude AS destinationLng,d.eta_minutes AS eta,d.updated_at AS updated FROM customer_orders o JOIN deliveries d ON d.order_id=o.id WHERE o.order_no=? AND o.customer_id=?",orderNo,customerId);
        return rows.isEmpty()?ResponseEntity.notFound().build():ResponseEntity.ok(rows.getFirst());
    }

    @PostMapping("/api/orders/{orderNo}/feedback") @ResponseBody
    public ResponseEntity<?> feedback(@PathVariable String orderNo,@RequestBody FeedbackRequest feedback,Authentication auth){
        long customerId=customerId(auth.getName());
        if(feedback.rating()<1||feedback.rating()>5)return ResponseEntity.badRequest().body(Map.of("error","Choose a rating from 1 to 5."));
        try{db.update("INSERT INTO customer_feedback(order_id,customer_id,rating,comment) SELECT id,?,?,? FROM customer_orders WHERE order_no=? AND customer_id=? AND status='DELIVERED'",customerId,feedback.rating(),blankNull(feedback.comment()),orderNo,customerId);return ResponseEntity.ok(Map.of("message","Thanks for sharing your feedback."));}
        catch(Exception e){return ResponseEntity.badRequest().body(Map.of("error","Feedback is available once an order is delivered."));}
    }
    public record FeedbackRequest(int rating,String comment){}

    @GetMapping("/driver/deliveries")
    public String driver(Model model){model.addAttribute("deliveries",db.queryForList("SELECT d.id AS deliveryId,d.status,d.latitude,d.longitude,d.eta_minutes AS eta,o.order_no AS orderNo,o.delivery_address AS address,c.name AS customer,c.phone,o.total FROM deliveries d JOIN customer_orders o ON o.id=d.order_id JOIN customers c ON c.id=o.customer_id WHERE d.status<>'DELIVERED' ORDER BY d.id DESC"));model.addAttribute("mapsKey",mapsKey);model.addAttribute("storeLat",storeLat);model.addAttribute("storeLng",storeLng);model.addAttribute("city",city);return "driver";}

    @PostMapping("/api/delivery/{deliveryId}/location") @ResponseBody
    public ResponseEntity<?> updateLocation(@PathVariable long deliveryId,@RequestBody LocationUpdate location){
        if(location.latitude()<-90||location.latitude()>90||location.longitude()<-180||location.longitude()>180)return ResponseEntity.badRequest().body(Map.of("error","Invalid GPS coordinates."));
        int n=db.update("UPDATE deliveries SET latitude=?,longitude=?,status=CASE WHEN status='PREPARING' THEN 'OUT_FOR_DELIVERY' ELSE status END,updated_at=CURRENT_TIMESTAMP WHERE id=? AND status<>'DELIVERED'",location.latitude(),location.longitude(),deliveryId);
        if(n>0){var targets=db.queryForList("SELECT o.destination_latitude,o.destination_longitude FROM customer_orders o JOIN deliveries d ON d.order_id=o.id WHERE d.id=?",deliveryId);if(!targets.isEmpty()&&targets.getFirst().get("DESTINATION_LATITUDE")!=null){double targetLat=((Number)targets.getFirst().get("DESTINATION_LATITUDE")).doubleValue(),targetLng=((Number)targets.getFirst().get("DESTINATION_LONGITUDE")).doubleValue();int eta=(int)Math.max(5,Math.ceil(distanceKm(location.latitude(),location.longitude(),targetLat,targetLng)/20*60*1.4));db.update("UPDATE deliveries SET eta_minutes=? WHERE id=?",eta,deliveryId);}}
        return n==0?ResponseEntity.notFound().build():ResponseEntity.ok(Map.of("updated",true));
    }
    public record LocationUpdate(double latitude,double longitude){}

    @PostMapping("/driver/deliveries/{deliveryId}/status")
    public String setDeliveryStatus(@PathVariable long deliveryId,@RequestParam String status,RedirectAttributes flash){
        if(!Set.of("PREPARING","READY_FOR_PICKUP","OUT_FOR_DELIVERY","DELIVERED").contains(status)){flash.addFlashAttribute("error","Invalid delivery status.");return "redirect:/driver/deliveries";}
        db.update("UPDATE deliveries SET status=?,updated_at=CURRENT_TIMESTAMP,eta_minutes=CASE WHEN ?='DELIVERED' THEN 0 ELSE eta_minutes END WHERE id=?",status,status,deliveryId);
        db.update("UPDATE customer_orders SET status=? WHERE id=(SELECT order_id FROM deliveries WHERE id=?)",status,deliveryId);
        flash.addFlashAttribute("success","Delivery status updated.");return "redirect:/driver/deliveries";
    }

    private long customerId(String email){Long id=db.query("SELECT customer_id FROM app_users WHERE email=? AND role='CUSTOMER'",rs->rs.next()?rs.getLong(1):null,email);if(id==null)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN);return id;}
    private String customerName(String email){return db.query("SELECT c.name FROM app_users u JOIN customers c ON c.id=u.customer_id WHERE u.email=?",rs->rs.next()?rs.getString(1):"",email);}
    private String blankNull(String value){return value==null||value.isBlank()?null:value.trim();}
    private double distanceKm(double lat1,double lon1,double lat2,double lon2){double dLat=Math.toRadians(lat2-lat1),dLng=Math.toRadians(lon2-lon1),a=Math.sin(dLat/2)*Math.sin(dLat/2)+Math.cos(Math.toRadians(lat1))*Math.cos(Math.toRadians(lat2))*Math.sin(dLng/2)*Math.sin(dLng/2);return 6371*2*Math.atan2(Math.sqrt(a),Math.sqrt(1-a));}
}

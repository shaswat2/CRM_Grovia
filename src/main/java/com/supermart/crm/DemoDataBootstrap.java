package com.supermart.crm;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/** Seeds clearly fictional local demo records once, so the UI has useful data on first launch. */
@Component
public class DemoDataBootstrap implements ApplicationRunner {
    private final JdbcTemplate db;
    private final Random random = new Random(20261214L);
    private static final double STORE_LAT=12.9716, STORE_LNG=77.5946;
    private static final List<String> NAMES=List.of(
            "Aarav Sharma","Ananya Iyer","Rohan Mehta","Priya Nair","Kabir Malhotra","Ishita Rao","Arjun Menon","Diya Patel","Vihaan Gupta","Meera Krishnan",
            "Aditya Kulkarni","Sana Khan","Neha Reddy","Karthik Suresh","Aisha Thomas","Dev Shah","Anika Bose","Rahul Verma","Tara Desai","Nikhil Joshi",
            "Saanvi Pillai","Ibrahim Sheikh","Maya Chawla","Vikram Bhat","Lavanya Ramesh","Aman Kapoor","Nandini Das","Reyansh Jain","Pooja Fernandes","Omkar Patil",
            "Zoya Siddiqui","Siddharth Rao","Kavya Menon","Manav Arora","Riya Ghosh","Yash Tiwari","Tanvi Shah","Pranav Nambiar","Simran Kaur","Ishaan Banerjee");
    private static final List<ProductSpec> PRODUCTS=loadProducts();

    public DemoDataBootstrap(JdbcTemplate db){this.db=db;}

    @Override public void run(ApplicationArguments args){
        seedCustomers();seedProducts();seedSuppliers();
        if(number("SELECT COUNT(*) FROM sales")==0)seedSales();
        if(number("SELECT COUNT(*) FROM expenses")==0)seedExpenses();
        if(number("SELECT COUNT(*) FROM customer_orders")==0)seedDeliveryOrders();
    }

    private void seedCustomers(){
        for(int i=0;i<NAMES.size();i++){
            String name=NAMES.get(i),slug=name.toLowerCase(Locale.ROOT).replaceAll("[^a-z]+",".").replaceAll("^\\.|\\.$","");
            String phone=String.format(Locale.ROOT,"900000%04d",i+1),email=slug+"."+(i+1)+"@example.com";
            if(number("SELECT COUNT(*) FROM customers WHERE email=?",email)==0)
                db.update("INSERT INTO customers(name,phone,email,loyalty_points,created_at) VALUES(?,?,?,?,?)",name,phone,email,(i*17)%480,Timestamp.valueOf(LocalDateTime.now().minusDays((i*7)%160)));
        }
    }
    private void seedProducts(){
        db.update("UPDATE products SET active=FALSE WHERE sku LIKE 'GRO-%' OR sku LIKE 'DAI-%' OR sku LIKE 'PRO-%' OR sku LIKE 'FRU-%' OR sku LIKE 'BAK-%' OR sku LIKE 'SNK-%' OR sku LIKE 'HOU-%' OR sku LIKE 'BEV-%' OR sku LIKE 'BAB-%' OR sku LIKE 'PER-%' OR sku LIKE 'FRZ-%'");
        for(ProductSpec p:PRODUCTS){
            if(number("SELECT COUNT(*) FROM products WHERE sku=?",p.sku)==0)
                db.update("INSERT INTO products(sku,name,category,unit,cost_price,sell_price,stock,reorder_level,image_url) VALUES(?,?,?,?,?,?,?,?,?)",p.sku,p.name,p.category,p.unit,BigDecimal.valueOf(p.cost),BigDecimal.valueOf(p.price),p.stock,p.reorder,p.imagePath);
            else db.update("UPDATE products SET name=?,category=?,unit=?,image_url=?,active=TRUE WHERE sku=?",p.name,p.category,p.unit,p.imagePath,p.sku);
        }
    }
    private static List<ProductSpec> loadProducts(){
        List<ProductSpec> products=new ArrayList<>();
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(new ClassPathResource("product-catalog.tsv").getInputStream(),StandardCharsets.UTF_8))){
            String line;int index=0;
            while((line=reader.readLine())!=null){
                if(line.isBlank()||line.startsWith("#"))continue;
                String[] fields=line.split("\\|",-1);
                if(fields.length<7)throw new IllegalStateException("Invalid product-catalog.tsv row: "+line);
                String name=fields[1].trim(),pack=fields[4].trim();
                if(pack.matches("(?i).*\\d\\s*(ml|litres?|liters?|l|kg|g|pcs|pieces|packs?|count|bags).*" )&&!name.toLowerCase(Locale.ROOT).contains(pack.toLowerCase(Locale.ROOT)))name+=" "+pack;
                String category=fields[3].trim();
                int price=switch(category){case "Beverages"->35+(index%5)*10;case "Dairy"->65+(index%5)*25;case "Groceries"->55+(index%5)*30;default->15+(index%5)*15;};
                int cost=Math.max(1,(int)Math.round(price*.72));
                products.add(new ProductSpec(fields[0].trim(),name,category,"each",cost,price,12+(index%20),5,fields[5].trim()));index++;
            }
        }catch(IOException e){throw new IllegalStateException("Could not load sourced product catalog",e);}
        if(products.size()<60)throw new IllegalStateException("Product catalog must contain at least 60 products");
        return List.copyOf(products);
    }
    private void seedSuppliers(){
        Object[][] rows={{"City Harvest Organics","Sanjay Rao","9000010001","orders@cityharvest.example","Fresh produce and seasonal fruit"},{"Mitra Dairy Cooperative","Lakshmi Nair","9000010002","supply@mitradairy.example","Milk, curd, paneer and cheese"},{"Daily Grain Traders","Rakesh Shah","9000010003","sales@dailygrain.example","Rice, lentils, flour and pantry staples"},{"Southside Bakery Supply","Maria Thomas","9000010004","hello@southsidebakery.example","Fresh breads and baked goods"}};
        for(Object[] s:rows)if(number("SELECT COUNT(*) FROM suppliers WHERE name=?",s[0])==0)db.update("INSERT INTO suppliers(name,contact_name,phone,email,notes) VALUES(?,?,?,?,?)",s);
    }
    private void seedSales(){
        List<Map<String,Object>> products=db.queryForList("SELECT id,sku,name,cost_price,sell_price FROM products WHERE active=TRUE ORDER BY id");
        List<Map<String,Object>> customers=db.queryForList("SELECT id,name FROM customers WHERE email LIKE '%@example.com' ORDER BY id");
        String[] payments={"Cash","UPI","Card"};
        for(int i=0;i<40;i++){
            Map<String,Object> customer=customers.get(random.nextInt(customers.size()));boolean walkIn=i%5==0;
            Long customerId=walkIn?null:((Number)customer.get("ID")).longValue();String customerName=walkIn?null:(String)customer.get("NAME");
            int lineCount=1+random.nextInt(4);Set<Integer> chosen=new LinkedHashSet<>();while(chosen.size()<lineCount)chosen.add(random.nextInt(products.size()));
            List<Map<String,Object>> basket=new ArrayList<>();BigDecimal subtotal=BigDecimal.ZERO,cost=BigDecimal.ZERO;
            for(int index:chosen){Map<String,Object> p=products.get(index);int qty=1+random.nextInt(3);BigDecimal price=(BigDecimal)p.get("SELL_PRICE"),unitCost=(BigDecimal)p.get("COST_PRICE");basket.add(Map.of("product",p,"qty",qty));subtotal=subtotal.add(price.multiply(BigDecimal.valueOf(qty)));cost=cost.add(unitCost.multiply(BigDecimal.valueOf(qty)));}
            BigDecimal discount=i%7==0?new BigDecimal("20.00"):BigDecimal.ZERO,total=subtotal.subtract(discount).setScale(2,RoundingMode.HALF_UP);
            LocalDateTime created=LocalDateTime.now().minusDays(random.nextInt(14)).minusHours(random.nextInt(12)).minusMinutes(random.nextInt(60));String receipt=String.format(Locale.ROOT,"DEMO-%04d",i+1);
            db.update("INSERT INTO sales(receipt_no,customer_id,customer_name,subtotal,discount,tax,total,cost_total,payment_method,created_at) VALUES(?,?,?,?,?,?,?,?,?,?)",receipt,customerId,customerName,subtotal,discount,BigDecimal.ZERO,total,cost,payments[random.nextInt(payments.length)],Timestamp.valueOf(created));
            long saleId=db.queryForObject("SELECT id FROM sales WHERE receipt_no=?",Long.class,receipt);
            for(Map<String,Object> row:basket){@SuppressWarnings("unchecked") Map<String,Object> p=(Map<String,Object>)row.get("product");int qty=(int)row.get("qty");BigDecimal price=(BigDecimal)p.get("SELL_PRICE"),unitCost=(BigDecimal)p.get("COST_PRICE");
                db.update("INSERT INTO sale_items(sale_id,product_id,product_name,sku,quantity,unit_price,cost_price,line_total) VALUES(?,?,?,?,?,?,?,?)",saleId,p.get("ID"),p.get("NAME"),p.get("SKU"),qty,price,unitCost,price.multiply(BigDecimal.valueOf(qty)));}
        }
    }
    private void seedExpenses(){String[] categories={"Rent & utilities","Staff","Transport","Packaging","Equipment"};String[] descriptions={"Store electricity and water","Weekend shift support","Local produce pickup","Paper carry bags","Cold storage servicing"};for(int i=0;i<12;i++){db.update("INSERT INTO expenses(category,description,amount,expense_date) VALUES(?,?,?,?)",categories[i%categories.length],descriptions[i%descriptions.length],BigDecimal.valueOf(350+random.nextInt(4650)),LocalDate.now().minusDays(i*2L+1));}}
    private void seedDeliveryOrders(){
        List<Map<String,Object>> customers=db.queryForList("SELECT id,name FROM customers WHERE email LIKE '%@example.com' ORDER BY id");
        List<Map<String,Object>> products=db.queryForList("SELECT id,sku,name,sell_price AS price FROM products WHERE active=TRUE ORDER BY id");
        for(int i=0;i<14;i++){
            Map<String,Object> customer=customers.get(i*2);String status=i<8?"DELIVERED":(i<11?"OUT_FOR_DELIVERY":"PREPARING");LocalDateTime created=LocalDateTime.now().minusDays(i<8?2+i:0).minusHours(i*2L);
            BigDecimal subtotal=BigDecimal.ZERO;List<Map<String,Object>> basket=new ArrayList<>();for(int n=0;n<2+(i%2);n++){Map<String,Object> p=products.get((i*3+n*5)%products.size());int qty=1+(i+n)%2;BigDecimal price=(BigDecimal)p.get("PRICE");subtotal=subtotal.add(price.multiply(BigDecimal.valueOf(qty)));basket.add(Map.of("product",p,"qty",qty));}
            BigDecimal fee=subtotal.compareTo(new BigDecimal("499"))>=0?BigDecimal.ZERO:new BigDecimal("30"),total=subtotal.add(fee);String orderNo=String.format(Locale.ROOT,"DEMO-GV-%04d",i+1),address=(i%2==0?"14, 3rd Cross Road, Indiranagar":"22, 5th Main Road, Jayanagar")+", Bengaluru 5600"+(i%2==0?38:41);
            db.update("INSERT INTO customer_orders(order_no,customer_id,subtotal,delivery_fee,total,payment_method,status,delivery_address,customer_note,created_at) VALUES(?,?,?,?,?,?,?,?,?,?)",orderNo,customer.get("ID"),subtotal,fee,total,"Cash on delivery",status,address,"Please call on arrival",Timestamp.valueOf(created));
            long orderId=db.queryForObject("SELECT id FROM customer_orders WHERE order_no=?",Long.class,orderNo);double lat=STORE_LAT+(random.nextDouble()-.5)*.035,lng=STORE_LNG+(random.nextDouble()-.5)*.035;
            db.update("INSERT INTO deliveries(order_id,status,latitude,longitude,eta_minutes,updated_at) VALUES(?,?,?,?,?,?)",orderId,status,lat,lng,status.equals("DELIVERED")?0:(status.equals("PREPARING")?38:18),Timestamp.valueOf(created.plusMinutes(12)));
            for(Map<String,Object> item:basket){@SuppressWarnings("unchecked") Map<String,Object> p=(Map<String,Object>)item.get("product");int qty=(int)item.get("qty");BigDecimal price=(BigDecimal)p.get("PRICE");db.update("INSERT INTO customer_order_items(order_id,product_id,product_name,sku,quantity,unit_price,line_total) VALUES(?,?,?,?,?,?,?)",orderId,p.get("ID"),p.get("NAME"),p.get("SKU"),qty,price,price.multiply(BigDecimal.valueOf(qty)));}
            if(status.equals("DELIVERED")&&i%2==0)db.update("INSERT INTO customer_feedback(order_id,customer_id,rating,comment,created_at) VALUES(?,?,?,?,?)",orderId,customer.get("ID"),4+(i%2),"Fresh items and friendly delivery. Thank you!",Timestamp.valueOf(created.plusHours(2)));
        }
    }
    private long number(String sql,Object...args){Long n=db.queryForObject(sql,Long.class,args);return n==null?0:n;}
    private record ProductSpec(String sku,String name,String category,String unit,int cost,int price,int stock,int reorder,String imagePath){}
}

package com.supermart.crm;

import tools.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;

import java.util.Map;
import java.util.regex.Pattern;

@RestController
public class CustomerChatController {
    private static final Pattern ORDER_NO=Pattern.compile("GV-[A-Z0-9-]{10,40}");
    private final JdbcTemplate db;private final String apiKey,model;private final RestClient client;
    public CustomerChatController(JdbcTemplate db,@Value("${grovia.openai.api-key:}") String apiKey,@Value("${grovia.openai.model}") String model){this.db=db;this.apiKey=apiKey;this.model=model;this.client=RestClient.builder().baseUrl("https://api.openai.com/v1").build();}
    public record ChatRequest(String message,String orderNo){}

    @PostMapping("/api/customer-chat") @ResponseBody
    public Map<String,String> chat(@RequestBody ChatRequest request,Authentication auth){
        String message=request.message()==null?"":request.message().trim();
        if(message.isBlank()||message.length()>1200)return Map.of("answer","Please enter a short question about your order or Grovia Market.","source","help");
        String context="No order selected.";
        if(request.orderNo()!=null&&ORDER_NO.matcher(request.orderNo()).matches()){
            var rows=db.queryForList("SELECT o.order_no,o.status,o.created_at,d.eta_minutes FROM customer_orders o JOIN deliveries d ON d.order_id=o.id JOIN app_users u ON u.customer_id=o.customer_id WHERE o.order_no=? AND u.email=?",request.orderNo(),auth.getName());
            if(!rows.isEmpty()){var o=rows.getFirst();context="Verified order "+o.get("order_no")+" is currently "+o.get("status")+". Current delivery estimate: "+o.get("eta_minutes")+" minutes.";}
        }
        if(!apiKey.isBlank()){
            try{
                String prompt="Customer question: "+message+"\nOrder context: "+context;
                JsonNode response=client.post().uri("/responses").header("Authorization","Bearer "+apiKey).body(Map.of(
                        "model",model,
                        "instructions","You are Grovia's friendly grocery delivery support assistant. Understand the customer's intent even when phrased informally. Answer concisely and empathetically using the verified order context only. Never invent an order status, promise a refund, claim a payment was made, or request passwords/OTP/card details. If the order cannot be verified, ask for the order number. For a cancellation or refund request, explain that a store agent must confirm it.",
                        "input",prompt)).retrieve().body(JsonNode.class);
                String text=extractText(response);
                if(!text.isBlank())return Map.of("answer",text,"source","ai");
            }catch(Exception ignored){/* Keep customer support available when the external model is temporarily unavailable. */}
        }
        return Map.of("answer",localAnswer(message,context),"source","help");
    }

    private String extractText(JsonNode response){
        if(response==null)return "";StringBuilder text=new StringBuilder();
        JsonNode output=response.path("output");if(!output.isArray())return "";
        for(JsonNode item:output)for(JsonNode content:item.path("content"))if(content.path("type").asText().equals("output_text")){
            if(!text.isEmpty())text.append('\n');text.append(content.path("text").asText(""));
        }
        return text.toString().trim();
    }
    private String localAnswer(String message,String context){
        String q=message.toLowerCase();
        if(q.contains("track")||q.contains("where")||q.contains("delivery")||q.contains("order"))return context+" Open My orders and choose Track order for the latest location. Live map updates need the store's Google Maps key and a driver's location sharing.";
        if(q.contains("cancel")||q.contains("refund")||q.contains("return"))return "I’ve noted that you need help with a cancellation or refund. A Grovia store manager needs to review it; please use the contact details on your receipt.";
        if(q.contains("late")||q.contains("delay")||q.contains("missing"))return "Sorry about that. "+context+" Check Track order for the latest update, or contact the store if the estimate has passed.";
        if(q.contains("payment")||q.contains("pay"))return "Home delivery currently supports cash on delivery. Online payment is not connected yet.";
        return "I can help with delivery status, tracking, payment, or an order that is late or needs attention. Add the order number in My orders so I can check its current status.";
    }
}

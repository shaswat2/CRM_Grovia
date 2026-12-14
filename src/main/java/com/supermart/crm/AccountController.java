package com.supermart.crm;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Locale;
import java.util.regex.Pattern;

@Controller
public class AccountController {
    private static final Pattern PHONE = Pattern.compile("[6-9][0-9]{9}");
    private final JdbcTemplate db;
    private final PasswordEncoder passwords;

    public AccountController(JdbcTemplate db, PasswordEncoder passwords) { this.db=db; this.passwords=passwords; }

    @Bean
    ApplicationRunner bootstrapOwner(@Value("${grovia.admin.email}") String email,
                                     @Value("${grovia.admin.password}") String password) {
        return args -> {
            Integer present=db.queryForObject("SELECT COUNT(*) FROM app_users WHERE LOWER(email)=LOWER(?)",Integer.class,email);
            if(present==null || present==0) db.update("INSERT INTO app_users(email,password_hash,role) VALUES(?,?,?)",email.toLowerCase(Locale.ROOT),passwords.encode(password),"OWNER");
        };
    }

    @GetMapping("/login") public String login(@RequestParam(required=false) String error, Model model) {
        model.addAttribute("loginError",error!=null); return "login";
    }

    @GetMapping("/register") public String register() { return "register"; }

    @PostMapping("/register")
    public String register(@RequestParam String name,@RequestParam String email,@RequestParam String phone,
                           @RequestParam String password,@RequestParam String confirmPassword,RedirectAttributes flash) {
        String cleanEmail=email.trim().toLowerCase(Locale.ROOT);
        if(name.isBlank() || cleanEmail.isBlank() || !PHONE.matcher(phone.trim()).matches() || password.length()<8 || !password.equals(confirmPassword)) {
            flash.addFlashAttribute("error","Enter your name, a valid 10-digit Indian mobile number, and matching passwords of at least 8 characters.");
            return "redirect:/register";
        }
        Integer exists=db.queryForObject("SELECT COUNT(*) FROM app_users WHERE LOWER(email)=?",Integer.class,cleanEmail);
        if(exists!=null && exists>0) { flash.addFlashAttribute("error","An account with that email already exists. Please sign in."); return "redirect:/register"; }
        db.update("INSERT INTO customers(name,phone,email) VALUES(?,?,?)",name.trim(),phone.trim(),cleanEmail);
        Long customerId=db.queryForObject("SELECT id FROM customers WHERE email=? ORDER BY id DESC LIMIT 1",Long.class,cleanEmail);
        db.update("INSERT INTO app_users(email,password_hash,role,customer_id) VALUES(?,?,?,?)",cleanEmail,passwords.encode(password),"CUSTOMER",customerId);
        flash.addFlashAttribute("registered","Your Grovia account is ready. Sign in to place an order.");
        return "redirect:/login";
    }

    @GetMapping("/continue") public String continueAfterLogin(Authentication auth) {
        return auth.getAuthorities().stream().anyMatch(a->a.getAuthority().equals("ROLE_OWNER"))?"redirect:/":"redirect:/shop";
    }

    @GetMapping({"/profile","/account"})
    public String profile(Authentication auth,Model model){
        var rows=db.queryForList("SELECT u.email,u.role,c.id AS customerId,c.name,c.phone,c.email AS customerEmail,c.loyalty_points AS points FROM app_users u LEFT JOIN customers c ON c.id=u.customer_id WHERE u.email=?",auth.getName());
        if(!rows.isEmpty())model.addAttribute("profile",rows.getFirst());
        model.addAttribute("owner",auth.getAuthorities().contains(new SimpleGrantedAuthority("ROLE_OWNER")));
        model.addAttribute("csrf",true);
        return "profile";
    }

    @PostMapping("/profile")
    public String updateProfile(Authentication auth,@RequestParam String name,@RequestParam String phone,RedirectAttributes flash){
        if(name.isBlank()||!PHONE.matcher(phone.trim()).matches()){flash.addFlashAttribute("error","Enter your name and a valid 10-digit Indian mobile number.");return "redirect:/profile";}
        db.update("UPDATE customers SET name=?,phone=? WHERE id=(SELECT customer_id FROM app_users WHERE email=?)",name.trim(),phone.trim(),auth.getName());
        flash.addFlashAttribute("success","Profile updated.");return "redirect:/profile";
    }
}

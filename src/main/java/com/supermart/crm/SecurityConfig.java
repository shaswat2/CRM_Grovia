package com.supermart.crm;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(auth -> auth
                .requestMatchers("/", "/css/**", "/js/**", "/images/**", "/login", "/register", "/shop", "/shop/**", "/error").permitAll()
                .requestMatchers("/api/customer-chat", "/api/shop/**", "/api/orders/**", "/track/**", "/my-orders", "/account").hasRole("CUSTOMER")
                .requestMatchers("/", "/products", "/products/**", "/sales", "/api/sales", "/customers", "/customers/**", "/suppliers", "/suppliers/**", "/expenses", "/reports", "/driver/**", "/api/delivery/**").hasRole("OWNER")
                .anyRequest().authenticated())
            .csrf(csrf -> csrf.ignoringRequestMatchers("/api/customer-chat", "/api/shop/**", "/api/orders/**", "/api/delivery/**"))
            .formLogin(form -> form.loginPage("/login").usernameParameter("email").defaultSuccessUrl("/continue", true).permitAll())
            .logout(logout -> logout.logoutSuccessUrl("/shop?loggedOut").permitAll());
        return http.build();
    }

    @Bean
    UserDetailsService userDetailsService(JdbcTemplate db) {
        return email -> db.query("SELECT email,password_hash,role FROM app_users WHERE LOWER(email)=LOWER(?)", (rs, n) ->
                User.withUsername(rs.getString("email")).password(rs.getString("password_hash")).roles(rs.getString("role")).build(), email)
                .stream().findFirst().orElseThrow(() -> new UsernameNotFoundException("Account not found"));
    }

    @Bean PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }
}

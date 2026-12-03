package org.enrollcheck.web;

import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;

/**
 * UI-13: every API call needs a signed-in user, except signing in; signed-out callers get 401 with a plain message
 * (the page itself, its assets and the sign-in screen load without one). Sign-in is a JSON call that starts a
 * session (cookie {@code SameSite=Strict}); state-changing requests from another origin are refused (OriginCheck).
 */
@Configuration
public class SecurityConfig {

  @Bean
  PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
  }

  @Bean
  UserDetailsService users(Accounts accounts) {
    List<org.springframework.security.core.userdetails.UserDetails> users = accounts.accounts().stream()
        .map(a -> User.withUsername(a.name()).password(a.passwordHash()).roles(a.role().name()).build())
        .toList();
    return new InMemoryUserDetailsManager(users);
  }

  @Bean
  SecurityContextRepository securityContextRepository() {
    return new HttpSessionSecurityContextRepository();
  }

  @Bean
  SecurityFilterChain api(HttpSecurity http, SecurityContextRepository contexts,
      @Value("${enrollcheck.web.allowed-origins:}") List<String> allowedOrigins) throws Exception {
    http
        .addFilterBefore(new OriginCheck(allowedOrigins.stream().filter(o -> !o.isBlank()).toList()),
            org.springframework.security.web.context.SecurityContextHolderFilter.class)
        .csrf(c -> c.disable())
        .securityContext(c -> c.securityContextRepository(contexts))
        .authorizeHttpRequests(a -> a
            .requestMatchers("/api/login").permitAll()
            .requestMatchers("/api/**").authenticated()
            .anyRequest().permitAll())
        .exceptionHandling(e -> e.authenticationEntryPoint((req, res, ex) -> {
          res.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
          res.setContentType("application/json");
          res.getWriter().write("{\"message\":\"Sign in to continue.\",\"problems\":[\"Sign in to continue.\"]}");
        }))
        .formLogin(f -> f.disable())
        .httpBasic(b -> b.disable())
        .logout(l -> l.disable());
    return http.build();
  }
}

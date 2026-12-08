package org.enrollcheck.web;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.enrollcheck.core.store.Role;
import org.enrollcheck.core.store.UserStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;

/**
 * Sign-in and roles (AC-01, AC-04, AC-05, UI-13, TI-07):
 *
 * <ul>
 *   <li>Signing in and out need no session; everything else under {@code /api} does, and signed-out callers get 401
 *       with a plain message. The page, its assets and the sign-in screen load without one.
 *   <li>{@code /api/platform/**} is for platform admins only, {@code /api/admin/**} for Org admins only, and the rest
 *       of the API (packets, approvals, audit) for Org admins and Staff: a platform admin sees no packet data.
 *   <li>Users come from the {@link UserStore}; people sign in with their email. A disabled account can't sign in.
 * </ul>
 *
 * <p>The session cookie is {@code SameSite=Strict} and HttpOnly; state-changing requests from another origin are
 * refused (OriginCheck). Writes also need Spring's cookie-to-header CSRF token: the {@code XSRF-TOKEN} cookie, echoed
 * in the {@code X-XSRF-TOKEN} header (NFR-13); signing in and out are exempt. DR-08: HSTS on secure requests, and the
 * Content Security Policy from {@code enrollcheck.web.content-security-policy} when set (the prod profile sets it).
 */
@Configuration
public class SecurityConfig {

  @Bean
  PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
  }

  /** DR-16: a user of an organization that is being deleted can't sign in (answered like an unknown email). */
  @Bean
  UserDetailsService users(UserStore users, org.enrollcheck.core.store.OrganizationStore orgs) {
    return email -> users.findByEmail(email).filter(u -> u.orgId() == null || orgs.active(u.orgId()))
        .map(SignedInUser::new)
        .orElseThrow(() -> new UsernameNotFoundException("no account"));
  }

  @Bean
  SecurityContextRepository securityContextRepository() {
    return new HttpSessionSecurityContextRepository();
  }

  @Bean
  SecurityFilterChain api(HttpSecurity http, SecurityContextRepository contexts, UserStore users,
      org.enrollcheck.core.store.OrganizationStore orgs,
      @Value("${enrollcheck.web.allowed-origins:}") List<String> allowedOrigins,
      @Value("${enrollcheck.web.content-security-policy:}") String contentSecurityPolicy) throws Exception {
    String platformAdmin = Role.PLATFORM_ADMIN.name();
    String orgAdmin = Role.ORG_ADMIN.name();
    String staff = Role.STAFF.name();
    http
        .addFilterBefore(new OriginCheck(allowedOrigins.stream().filter(o -> !o.isBlank()).toList()),
            org.springframework.security.web.context.SecurityContextHolderFilter.class)
        // AC-04, AC-06: the account is read again on every request, before any role check.
        .addFilterAfter(new CurrentAccountFilter(users, orgs),
            org.springframework.security.web.context.SecurityContextHolderFilter.class)
        // DR-07: requestId (first, so refused requests are logged too) and orgId on every log line of the request,
        // and one access line per API request.
        .addFilterBefore(new RequestLogContext(), OriginCheck.class)
        .addFilterAfter(new RequestLogContext.Organization(), CurrentAccountFilter.class)
        .csrf(c -> c.spa().ignoringRequestMatchers("/api/auth/login", "/api/auth/logout"))
        .headers(h -> {
          // Sent only on HTTPS requests (directly, or through a proxy's X-Forwarded-Proto in prod).
          h.httpStrictTransportSecurity(t -> t.includeSubDomains(true).maxAgeInSeconds(31_536_000));
          if (!contentSecurityPolicy.isBlank()) {
            h.contentSecurityPolicy(p -> p.policyDirectives(contentSecurityPolicy));
          }
        })
        .securityContext(c -> c.securityContextRepository(contexts))
        .authorizeHttpRequests(a -> a
            .requestMatchers("/api/auth/login", "/api/auth/logout").permitAll()
            .requestMatchers("/api/me").authenticated()
            .requestMatchers("/api/platform/**").hasRole(platformAdmin)
            .requestMatchers("/api/admin/**").hasRole(orgAdmin)
            .requestMatchers("/api/**").hasAnyRole(orgAdmin, staff)
            .anyRequest().permitAll())
        .exceptionHandling(e -> e
            .authenticationEntryPoint((req, res, ex) -> write(res, HttpServletResponse.SC_UNAUTHORIZED,
                "Sign in to continue."))
            .accessDeniedHandler((req, res, ex) -> write(res, HttpServletResponse.SC_FORBIDDEN,
                ex instanceof org.springframework.security.web.csrf.CsrfException
                    ? "This page is out of date. Reload it and try again." : "Your account can't do this.")))
        .formLogin(f -> f.disable())
        .httpBasic(b -> b.disable())
        .logout(l -> l.disable());
    return http.build();
  }

  private static void write(HttpServletResponse res, int status, String message) throws IOException {
    res.setStatus(status);
    res.setContentType("application/json");
    res.getWriter().write("{\"message\":\"" + message + "\",\"problems\":[\"" + message + "\"]}");
  }
}

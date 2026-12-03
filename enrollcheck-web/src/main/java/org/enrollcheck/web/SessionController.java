package org.enrollcheck.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.security.Principal;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** UI-13: POST /api/login, POST /api/logout, GET /api/me. */
@RestController
public class SessionController {

  public record Login(String name, String password) {}

  public record CurrentUser(String name, String role) {}

  private final AuthenticationManager authentication;
  private final SecurityContextRepository contexts;

  public SessionController(UserDetailsService users, PasswordEncoder encoder, SecurityContextRepository contexts) {
    var provider = new DaoAuthenticationProvider(users);
    provider.setPasswordEncoder(encoder);
    this.authentication = new ProviderManager(provider);
    this.contexts = contexts;
  }

  @PostMapping("/api/login")
  public ResponseEntity<?> login(@RequestBody Login login, HttpServletRequest req, HttpServletResponse res) {
    try {
      Authentication auth = authentication.authenticate(
          new UsernamePasswordAuthenticationToken(login.name(), login.password()));
      req.getSession(true);
      req.changeSessionId();
      var context = SecurityContextHolder.createEmptyContext();
      context.setAuthentication(auth);
      SecurityContextHolder.setContext(context);
      contexts.saveContext(context, req, res);
      return ResponseEntity.ok(current(auth));
    } catch (BadCredentialsException e) {
      return error("That name and password don't match an account.");
    } catch (AuthenticationException e) {
      return error("Signing in didn't work. Try again.");
    }
  }

  @PostMapping("/api/logout")
  @org.springframework.web.bind.annotation.ResponseStatus(HttpStatus.NO_CONTENT)
  public void logout(HttpServletRequest req) {
    var session = req.getSession(false);
    if (session != null) {
      session.invalidate();
    }
    SecurityContextHolder.clearContext();
  }

  @GetMapping("/api/me")
  public CurrentUser me(Authentication auth) {
    return current(auth);
  }

  static CurrentUser current(Authentication auth) {
    String role = auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN")) ? "ADMIN" : "STAFF";
    return new CurrentUser(auth.getName(), role);
  }

  /** The signed-in user's name: who every decision is recorded under (FR-16, UI-08). */
  static String name(Principal principal) {
    return principal.getName();
  }

  private static ResponseEntity<ApiErrors.ErrorBody> error(String m) {
    return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(new ApiErrors.ErrorBody(m, java.util.List.of(m)));
  }
}

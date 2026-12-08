package org.enrollcheck.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.enrollcheck.core.store.OrganizationStore;
import org.enrollcheck.core.store.UserStore;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Sign-in (AC-01, AC-05, UI-13): {@code POST /api/auth/login} with {@code {email, password}}, {@code POST
 * /api/auth/logout}, and {@code GET /api/me}, in the shapes agreed with the frontend (DECISIONS "Sign-in API").
 */
@RestController
public class AuthController {

  public record Login(String email, String password) {}

  /** {@code timeZone}: the organization's IANA zone (DR-17); the browser shows every time in it. */
  public record OrganizationRef(String orgId, String name, String timeZone) {}

  /** {@code organization} is null only for a platform admin. */
  public record CurrentUser(String userId, String name, String email, String role, OrganizationRef organization) {}

  /** The same message for an unknown email, a wrong password and a disabled account: it reveals no accounts. */
  static final String BAD_SIGN_IN = "That email and password don't match an account.";

  private final AuthenticationManager authentication;
  private final SecurityContextRepository contexts;
  private final UserStore users;
  private final OrganizationStore orgs;
  private final Clock clock;
  private final SignInLimiter limiter;
  private final OrgTime time;

  public AuthController(UserDetailsService accounts, PasswordEncoder encoder, SecurityContextRepository contexts,
      UserStore users, OrganizationStore orgs, Clock clock, SignInLimiter limiter, OrgTime time) {
    var provider = new DaoAuthenticationProvider(accounts);
    provider.setPasswordEncoder(encoder);
    // The password is checked first and "active" after it, so a disabled account answers as slowly as a wrong
    // password: response times reveal nothing about which accounts exist or are disabled.
    provider.setPreAuthenticationChecks(user -> { });
    provider.setPostAuthenticationChecks(user -> {
      if (!user.isEnabled()) {
        throw new org.springframework.security.authentication.DisabledException("disabled");
      }
    });
    this.authentication = new ProviderManager(provider);
    this.contexts = contexts;
    this.users = users;
    this.orgs = orgs;
    this.clock = clock;
    this.limiter = limiter;
    this.time = time;
  }

  @PostMapping("/api/auth/login")
  public ResponseEntity<?> login(@RequestBody(required = false) Login login, HttpServletRequest req,
      HttpServletResponse res) {
    if (login == null || login.email() == null || login.password() == null) {
      return error(BAD_SIGN_IN);
    }
    // DR-14: recorded first, then counted; while locked the password is not checked. Unknown emails count the same.
    var start = limiter.begin(login.email(), req.getRemoteAddr());
    if (start instanceof SignInLimiter.Locked locked) {
      return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
          .header(org.springframework.http.HttpHeaders.RETRY_AFTER, String.valueOf(locked.retryAfter().toSeconds()))
          .body(new ApiErrors.ErrorBody(SignInLimiter.LOCKED, List.of(SignInLimiter.LOCKED)));
    }
    var allowed = (SignInLimiter.Allowed) start;
    Authentication auth;
    try {
      auth = authentication.authenticate(new UsernamePasswordAuthenticationToken(login.email(), login.password()));
    } catch (AuthenticationException e) {
      limiter.failed(allowed);
      return error(BAD_SIGN_IN);
    }
    limiter.succeeded(allowed);
    // A new session id at sign-in (session fixation), then the security context in it.
    req.getSession(true);
    req.changeSessionId();
    var context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(auth);
    SecurityContextHolder.setContext(context);
    contexts.saveContext(context, req, res);
    var user = (SignedInUser) auth.getPrincipal();
    users.recordSignIn(user.userId(), clock.instant());
    return ResponseEntity.ok(current(user));
  }

  /** Always 204, also when the session has already expired (AC-05). */
  @PostMapping("/api/auth/logout")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void logout(HttpServletRequest req) {
    var session = req.getSession(false);
    if (session != null) {
      session.invalidate();
    }
    SecurityContextHolder.clearContext();
  }

  @GetMapping("/api/me")
  public CurrentUser me(Authentication auth) {
    if (auth.getPrincipal() instanceof SignedInUser u) {
      return current(u);
    }
    // A mock user in tests.
    return new CurrentUser(null, auth.getName(), auth.getName(),
        auth.getAuthorities().stream().findFirst().map(a -> a.getAuthority().replace("ROLE_", "")).orElse(""), null);
  }

  private CurrentUser current(SignedInUser u) {
    OrganizationRef org = u.orgId().flatMap(orgs::find)
        .map(o -> new OrganizationRef(o.orgId().toString(), o.name(), time.zone(o.orgId()).getId())).orElse(null);
    return new CurrentUser(u.userId().toString(), u.name(), u.email(), u.role().name(), org);
  }

  private static ResponseEntity<ApiErrors.ErrorBody> error(String m) {
    return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(new ApiErrors.ErrorBody(m, List.of(m)));
  }

  /** For the users API: whether this id is the signed-in user's own. */
  static boolean isSelf(SignedInUser me, UUID userId) {
    return me.userId().equals(userId);
  }
}

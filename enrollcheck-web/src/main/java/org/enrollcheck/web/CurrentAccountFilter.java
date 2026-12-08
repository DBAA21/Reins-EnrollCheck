package org.enrollcheck.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.enrollcheck.core.store.UserStore;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * AC-04, AC-06: role checks use the account as it is now, not as it was at sign-in. On every request the signed-in
 * user is read again from the {@link UserStore}: a disabled or deleted account loses its session at once, and a
 * changed role or name applies to the very next request (so a demoted Org admin can't promote themselves back).
 * One indexed lookup per request, and for a user of an organization one more: DR-16, a session of an organization
 * that is being deleted ends at once.
 */
final class CurrentAccountFilter extends OncePerRequestFilter {

  private final UserStore users;
  private final org.enrollcheck.core.store.OrganizationStore orgs;

  CurrentAccountFilter(UserStore users, org.enrollcheck.core.store.OrganizationStore orgs) {
    this.users = users;
    this.orgs = orgs;
  }

  @Override
  protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
      throws ServletException, IOException {
    var auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null && auth.getPrincipal() instanceof SignedInUser before) {
      var now = users.findById(before.userId()).filter(u -> u.active())
          .filter(u -> u.orgId() == null || orgs.active(u.orgId()));
      if (now.isEmpty()) {
        SecurityContextHolder.clearContext();
        var session = req.getSession(false);
        if (session != null) {
          session.invalidate();
        }
      } else if (now.get().role() != before.role() || !now.get().name().equals(before.name())) {
        var fresh = new SignedInUser(now.get());
        fresh.eraseCredentials();
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(fresh, null,
            fresh.getAuthorities()));
        SecurityContextHolder.setContext(context);
        var session = req.getSession(false);
        if (session != null) {
          session.setAttribute(
              org.springframework.security.web.context.HttpSessionSecurityContextRepository
                  .SPRING_SECURITY_CONTEXT_KEY, context);
        }
      }
    }
    chain.doFilter(req, res);
  }
}

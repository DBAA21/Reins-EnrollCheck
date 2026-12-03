package org.enrollcheck.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * NFR-13, UI-13: a state-changing request whose browser says it comes from another origin is refused (403). The
 * session cookie is SameSite=Strict, but "same site" covers every port on localhost, so another local page could
 * still send it; the Origin header tells them apart. Requests without an Origin header (curl, the CLI, tests) are
 * not cross-site browser requests and pass. {@code enrollcheck.web.allowed-origins} lists extra origins, such as a
 * development server.
 */
public class OriginCheck extends OncePerRequestFilter {

  private static final Set<String> SAFE = Set.of("GET", "HEAD", "OPTIONS");

  private final List<String> allowed;

  public OriginCheck(List<String> allowed) {
    this.allowed = List.copyOf(allowed);
  }

  @Override
  protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
      throws ServletException, IOException {
    String origin = req.getHeader("Origin");
    if (origin == null || SAFE.contains(req.getMethod()) || origin.equals(self(req)) || allowed.contains(origin)) {
      chain.doFilter(req, res);
      return;
    }
    res.setStatus(HttpServletResponse.SC_FORBIDDEN);
    res.setContentType("application/json");
    res.getWriter().write("{\"message\":\"This request came from another site and was refused.\","
        + "\"problems\":[\"This request came from another site and was refused.\"]}");
  }

  static String self(HttpServletRequest req) {
    int port = req.getServerPort();
    boolean defaultPort = "http".equals(req.getScheme()) && port == 80 || "https".equals(req.getScheme()) && port == 443;
    return req.getScheme() + "://" + req.getServerName() + (defaultPort ? "" : ":" + port);
  }
}

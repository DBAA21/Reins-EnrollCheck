package org.enrollcheck.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * DR-07: every log line written while a request is handled carries {@code requestId} and, for a signed-in user of an
 * organization, {@code orgId} (in the MDC; the structured JSON log includes both). This filter runs first in the
 * security chain, so even a request refused as cross-site gets an id and an access line; {@link Organization} adds
 * the orgId once the signed-in user is known. The request id comes from the
 * proxy's {@code X-Request-Id} when it looks like one, otherwise a new UUID, and is echoed back. Each API request
 * ends with one access line: method, path, status and time. Never a query string, a body or a header value.
 */
public class RequestLogContext extends OncePerRequestFilter {

  static final String REQUEST_ID = "requestId";
  static final String ORG_ID = "orgId";

  private static final Logger access = LoggerFactory.getLogger("org.enrollcheck.web.access");
  private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9-]{8,64}");

  @Override
  protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
      throws ServletException, IOException {
    String incoming = req.getHeader("X-Request-Id");
    String requestId = incoming != null && SAFE_ID.matcher(incoming).matches() ? incoming : UUID.randomUUID().toString();
    long start = System.nanoTime();
    MDC.put(REQUEST_ID, requestId);
    res.setHeader("X-Request-Id", requestId);
    try {
      chain.doFilter(req, res);
    } finally {
      if (req.getRequestURI().startsWith("/api/")) {
        access.info("{} {} {} {}ms", req.getMethod(), req.getRequestURI(), res.getStatus(),
            (System.nanoTime() - start) / 1_000_000);
      }
      MDC.remove(REQUEST_ID);
      MDC.remove(ORG_ID);
    }
  }

  /** Puts the signed-in user's organization in the MDC; runs after the account is loaded. The outer filter clears it. */
  public static class Organization extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
        throws ServletException, IOException {
      var auth = SecurityContextHolder.getContext().getAuthentication();
      SignedInUser.of(auth).flatMap(SignedInUser::orgId).ifPresent(o -> MDC.put(ORG_ID, o.toString()));
      chain.doFilter(req, res);
    }
  }
}

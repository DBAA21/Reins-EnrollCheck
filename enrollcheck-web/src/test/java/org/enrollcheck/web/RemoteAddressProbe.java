package org.enrollcheck.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Test-only (src/test): shows the client address and scheme the server settled on, so SessionPersistenceIT can check
 * which forwarded headers were trusted (DR-08). Not under /api, and absent from the built app.
 */
@RestController
class RemoteAddressProbe {

  @GetMapping("/test-only/remote-address")
  String remoteAddress(HttpServletRequest req) {
    return req.getRemoteAddr() + " " + req.getScheme();
  }
}

package org.enrollcheck.web;

import java.security.Principal;
import org.enrollcheck.core.store.OrgId;
import org.springframework.security.access.AccessDeniedException;

/**
 * TI-02: the organization of a request comes only from the signed-in user's session, never from the request itself.
 * Controllers ask here and pass the result to the org-scoped stores (TI-01).
 */
public final class CurrentOrg {

  private CurrentOrg() {}

  /** The signed-in user's organization; 403 for anyone without one (a platform admin, TI-07). */
  public static OrgId of(Principal principal) {
    return SignedInUser.of(principal).flatMap(SignedInUser::orgId)
        .orElseThrow(() -> new AccessDeniedException("This needs a user of an organization."));
  }

  public static SignedInUser user(Principal principal) {
    return SignedInUser.of(principal).orElseThrow(() -> new AccessDeniedException("Sign in to continue."));
  }
}

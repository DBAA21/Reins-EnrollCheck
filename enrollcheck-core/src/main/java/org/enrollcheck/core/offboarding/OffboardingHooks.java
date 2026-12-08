package org.enrollcheck.core.offboarding;

import java.util.concurrent.CompletionStage;
import org.enrollcheck.core.store.OrgId;

/** DR-16: what the host app does for an organization that is being deleted, outside the stores. */
public interface OffboardingHooks {

  /**
   * Stops the organization's running and queued reviews and its approval timers. The stage completes when they have
   * stopped; the job waits for it only up to its drain timeout, then goes on.
   */
  CompletionStage<?> drain(OrgId orgId);

  /** Drops whatever the app caches for the organization (clients with decrypted keys, packet caches). Blocking. */
  void evict(OrgId orgId);

  OffboardingHooks NONE = new OffboardingHooks() {
    @Override
    public CompletionStage<?> drain(OrgId orgId) {
      return java.util.concurrent.CompletableFuture.completedFuture(null);
    }

    @Override
    public void evict(OrgId orgId) {
    }
  };
}

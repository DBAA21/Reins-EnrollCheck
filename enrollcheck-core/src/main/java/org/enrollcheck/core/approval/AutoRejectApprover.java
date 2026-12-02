package org.enrollcheck.core.approval;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.enrollcheck.core.model.Action;

/** Rejects every action. For eval runs, which record actions but never execute them (FR-24). */
public final class AutoRejectApprover implements Approver {

  @Override
  public CompletionStage<Decision> decide(String packetId, Action action) {
    return CompletableFuture.completedFuture(Decision.rejected("policy:auto-reject", "eval runs never execute actions"));
  }
}

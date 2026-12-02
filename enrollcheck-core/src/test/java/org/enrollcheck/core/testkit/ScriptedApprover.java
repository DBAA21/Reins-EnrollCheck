package org.enrollcheck.core.testkit;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import org.enrollcheck.core.approval.Approver;
import org.enrollcheck.core.approval.Decision;
import org.enrollcheck.core.model.Action;

/** An Approver whose answers are scripted by the test. Records every action it was asked about. */
public final class ScriptedApprover implements Approver {

  private final Function<Action, CompletionStage<Decision>> answer;
  private final List<Action> asked = new CopyOnWriteArrayList<>();

  public ScriptedApprover(Function<Action, CompletionStage<Decision>> answer) {
    this.answer = answer;
  }

  public static ScriptedApprover approving() {
    return new ScriptedApprover(a -> CompletableFuture.completedFuture(Decision.approved("tester")));
  }

  public static ScriptedApprover rejecting() {
    return new ScriptedApprover(a -> CompletableFuture.completedFuture(Decision.rejected("tester", "not now")));
  }

  public static ScriptedApprover failing() {
    return new ScriptedApprover(a -> CompletableFuture.failedFuture(new IllegalStateException("console closed")));
  }

  public static ScriptedApprover silent() {
    return new ScriptedApprover(a -> new CompletableFuture<>());
  }

  @Override
  public CompletionStage<Decision> decide(String packetId, Action action) {
    asked.add(action);
    return answer.apply(action);
  }

  public List<Action> asked() {
    return List.copyOf(asked);
  }
}

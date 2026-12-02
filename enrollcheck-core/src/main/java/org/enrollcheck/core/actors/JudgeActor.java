package org.enrollcheck.core.actors;

import akka.actor.typed.ActorRef;
import akka.actor.typed.Behavior;
import akka.actor.typed.javadsl.Behaviors;
import akka.pattern.StatusReply;
import java.util.List;
import java.util.Map;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingStatus;

/**
 * Verifies findings. M1 ships a stub that verifies everything and logs exactly one VERDICT per
 * finding (FR-13). The code pre-check, the Claude verdict and the revision loop arrive in M3 behind
 * the same protocol.
 */
public final class JudgeActor {

  public static final String STUB_REASON = "stub judge (M1): every finding is verified";

  public sealed interface Command {}

  public record Verify(List<Finding> findings, ActorRef<StatusReply<Verdicts>> replyTo) implements Command {
    public Verify {
      findings = List.copyOf(findings);
    }
  }

  /** The same findings with their final status and reason. */
  public record Verdicts(List<Finding> findings) {
    public Verdicts {
      findings = List.copyOf(findings);
    }
  }

  public static Behavior<Command> stub(Trajectory trajectory) {
    return Behaviors.receive(Command.class)
        .onMessage(Verify.class, m -> {
          List<Finding> verified = m.findings().stream()
              .map(f -> f.withVerdict(FindingStatus.VERIFIED, STUB_REASON))
              .toList();
          for (Finding f : verified) {
            trajectory.log(EventType.VERDICT, Map.of(
                "findingId", f.findingId(), "verdict", f.status().name(), "reason", STUB_REASON));
          }
          m.replyTo().tell(StatusReply.success(new Verdicts(verified)));
          return Behaviors.same();
        })
        .build();
  }

  private JudgeActor() {}
}

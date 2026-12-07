package org.enrollcheck.core.actors;

import akka.actor.typed.ActorRef;
import akka.actor.typed.Behavior;
import akka.actor.typed.SupervisorStrategy;
import akka.actor.typed.javadsl.AbstractBehavior;
import akka.actor.typed.javadsl.ActorContext;
import akka.actor.typed.javadsl.Behaviors;
import akka.actor.typed.javadsl.Receive;
import akka.pattern.StatusReply;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.enrollcheck.core.config.EnrollCheckSettings;
import org.enrollcheck.core.llm.ContentBlock;
import org.enrollcheck.core.llm.LlmCallException;
import org.enrollcheck.core.llm.LlmClient;
import org.enrollcheck.core.llm.LlmMessage;
import org.enrollcheck.core.llm.LlmRequest;
import org.enrollcheck.core.llm.LlmResponse;
import org.enrollcheck.core.llm.Purpose;
import org.enrollcheck.core.llm.SchemaValidator;
import org.enrollcheck.core.llm.StopReason;
import org.enrollcheck.core.llm.ToolDef;
import org.enrollcheck.core.llm.ToolResult;
import org.enrollcheck.core.model.Budget;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.core.model.Origin;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.core.model.Usage;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.core.verify.CitationCheck;

/**
 * Verifies one round of findings (FR-12, FR-13). For each {@link Verify}:
 *
 * <ol>
 *   <li>The code pre-check ({@link CitationCheck}) runs on every finding. A finding that fails it is
 *       REJECTED with no LLM call.
 *   <li>The findings that pass go to Claude in one call (one per round, owner decision 2026-12-02), with
 *       one tool, submit_verdicts, that must give exactly one verdict per finding id. Invalid output gets
 *       one corrective retry, then the request fails (FR-09 pattern).
 *   <li>Status: VERIFIED stays VERIFIED. A REJECTED finding becomes UNVERIFIED (final, shown to the
 *       human) when it came from a rule, which the Reviewer cannot revise, or when this is the last round;
 *       otherwise it stays REJECTED and the session sends it back to the Reviewer (FR-14).
 * </ol>
 *
 * <p>Each finding gets one VERDICT event per round; {@code final} is true unless its status is
 * REJECTED. Caps are checked before each call (NFR-06). When an LLM call fails after the client's
 * retries, the Judge replies the error first and then throws, so supervision restarts it with backoff
 * ({@link #supervised}).
 */
public final class JudgeActor extends AbstractBehavior<JudgeActor.Command> {

  public static final String STUB_REASON = "stub judge (M1): every finding is verified";

  public sealed interface Command {}

  /**
   * Judge {@code findings} in round {@code round} (0 is the first). {@code lastRound}: no revision
   * follows, so a rejection is final. {@code budget} null means no cap (stub use only).
   */
  public record Verify(
      Packet packet, List<Finding> findings, int round, boolean lastRound, Budget budget, Usage usedSoFar,
      ActorRef<StatusReply<Verdicts>> replyTo) implements Command {
    public Verify {
      findings = List.copyOf(findings);
    }

    /** One round with no packet and no caps: for stub judges in tests. */
    public Verify(List<Finding> findings, ActorRef<StatusReply<Verdicts>> replyTo) {
      this(null, findings, 0, true, null, Usage.NONE, replyTo);
    }
  }

  /** The same findings with their status and reason after this round, and what the round cost. */
  public record Verdicts(List<Finding> findings, Usage usage) {
    public Verdicts {
      findings = List.copyOf(findings);
    }

    public Verdicts(List<Finding> findings) {
      this(findings, Usage.NONE);
    }
  }

  private record LlmAnswered(LlmResponse response, Throwable error, long latencyMs) implements Command {}

  /** Builds a session's Judge. */
  @FunctionalInterface
  public interface Factory {
    Behavior<Command> create(EnrollCheckPlugin plugin, Trajectory trajectory);
  }

  /** The M1 stub: verifies everything, one final VERDICT per finding. For tests that don't exercise the Judge. */
  public static Behavior<Command> stub(Trajectory trajectory) {
    return Behaviors.receive(Command.class)
        .onMessage(Verify.class, m -> {
          List<Finding> verified = m.findings().stream()
              .map(f -> f.withVerdict(FindingStatus.VERIFIED, STUB_REASON))
              .toList();
          for (Finding f : verified) {
            trajectory.log(EventType.VERDICT, Map.of(
                "findingId", f.findingId(), "verdict", f.status().name(), "status", f.status().name(),
                "reason", STUB_REASON, "by", "stub", "round", m.round(), "final", true));
          }
          m.replyTo().tell(StatusReply.success(new Verdicts(verified)));
          return Behaviors.same();
        })
        .build();
  }

  /** The Judge wrapped in restart-with-backoff supervision for LLM call failures (SPEC section 7). */
  public static Behavior<Command> supervised(
      EnrollCheckPlugin plugin, LlmClient llm, EnrollCheckSettings settings, Trajectory trajectory, Duration minBackoff) {
    return Behaviors.supervise(create(plugin, llm, settings, trajectory))
        .onFailure(LlmCallException.class,
            SupervisorStrategy.restartWithBackoff(minBackoff, minBackoff.multipliedBy(10), 0.2).withMaxRestarts(3));
  }

  public static Behavior<Command> create(
      EnrollCheckPlugin plugin, LlmClient llm, EnrollCheckSettings settings, Trajectory trajectory) {
    return Behaviors.setup(ctx -> new JudgeActor(ctx, plugin, llm, settings, trajectory));
  }

  private final EnrollCheckPlugin plugin;
  private final LlmClient llm;
  private final EnrollCheckSettings settings;
  private final Trajectory trajectory;
  private Job job;

  private JudgeActor(
      ActorContext<Command> ctx, EnrollCheckPlugin plugin, LlmClient llm, EnrollCheckSettings settings,
      Trajectory trajectory) {
    super(ctx);
    this.plugin = plugin;
    this.llm = llm;
    this.settings = settings;
    this.trajectory = trajectory;
  }

  @Override
  public Receive<Command> createReceive() {
    return newReceiveBuilder()
        .onMessage(Verify.class, this::onVerify)
        .onMessage(LlmAnswered.class, this::onLlmAnswered)
        .build();
  }

  private Behavior<Command> onVerify(Verify m) {
    if (job != null) {
      m.replyTo().tell(StatusReply.error(
          new ReviewFailure(ReviewFailure.Kind.BUSY, "a verification is already in progress", Usage.NONE)));
      return this;
    }
    if (m.packet() == null) {
      m.replyTo().tell(StatusReply.error(
          new ReviewFailure(ReviewFailure.Kind.INVALID_OUTPUT, "the real Judge needs the packet", Usage.NONE)));
      return this;
    }
    job = new Job(m);
    for (Finding f : m.findings()) {
      List<String> problems = CitationCheck.problems(f, m.packet(), plugin);
      if (problems.isEmpty()) {
        job.remaining.add(f);
      } else {
        job.decided.put(f.findingId(), new Decided(false, "pre-check: " + String.join("; ", problems), "code"));
      }
    }
    if (job.remaining.isEmpty()) {
      succeed();
      return this;
    }
    job.tool = JudgePrompts.verdictTool(job.remaining.stream().map(Finding::findingId).toList());
    job.messages.add(LlmMessage.User.text(JudgePrompts.user(plugin, m.packet(), job.remaining)));
    callModel();
    return this;
  }

  private void callModel() {
    Budget budget = job.request.budget();
    if (budget != null) {
      String cap = budget.exceededBy(job.request.usedSoFar().plus(job.usage));
      if (cap != null) {
        trajectory.log(EventType.BUDGET_EXCEEDED, Map.of("purpose", Purpose.JUDGE.name(), "cap", cap));
        fail(new ReviewFailure(ReviewFailure.Kind.BUDGET_EXCEEDED, "cap reached: " + cap, job.usage));
        return;
      }
    }
    var request = new LlmRequest(Purpose.JUDGE, JudgePrompts.system(plugin), job.messages, List.of(job.tool), settings.maxTokens());
    trajectory.log(EventType.LLM_REQUEST, Map.of(
        "purpose", Purpose.JUDGE.name(), "provider", llm.provider(), "model", llm.model(), "messages", job.messages.size(),
        "tools", List.of(job.tool.name()), "round", job.request.round()));
    long start = System.nanoTime();
    getContext().pipeToSelf(llm.complete(request),
        (resp, err) -> new LlmAnswered(resp, err, (System.nanoTime() - start) / 1_000_000));
  }

  private Behavior<Command> onLlmAnswered(LlmAnswered m) {
    if (job == null) {
      return this;
    }
    if (m.error() != null) {
      Throwable cause = m.error() instanceof java.util.concurrent.CompletionException && m.error().getCause() != null
          ? m.error().getCause() : m.error();
      trajectory.log(EventType.ERROR, Map.of("step", Purpose.JUDGE.name(), "cause", String.valueOf(cause)));
      LlmCallException lce = cause instanceof LlmCallException e
          ? e : new LlmCallException(LlmCallException.Kind.OTHER, String.valueOf(cause), cause);
      logRetries(lce.earlierFailures());
      fail(new ReviewFailure(ReviewFailure.Kind.LLM_FAILED, lce.getMessage(), job.usage));
      throw lce;
    }
    LlmResponse r = m.response();
    logRetries(r.retriedFailures());
    double cost = settings.pricing().cost(r);
    var uses = r.toolUses();
    job.usage = job.usage.plus(new Usage(1, uses.size(), r.inputTokens(), r.outputTokens(), cost));
    trajectory.llm(EventType.LLM_RESPONSE, Map.of(
        "purpose", Purpose.JUDGE.name(), "model", r.model(), "stopReason", r.stopReason().name(),
        "costUsd", cost, "toolCalls", uses.stream().map(ContentBlock.ToolUse::name).toList()),
        m.latencyMs(), r.inputTokens(), r.outputTokens());

    if (r.stopReason() == StopReason.REFUSAL || r.stopReason() == StopReason.MAX_TOKENS) {
      var kind = r.stopReason() == StopReason.REFUSAL ? LlmCallException.Kind.REFUSAL : LlmCallException.Kind.TRUNCATED;
      trajectory.log(EventType.ERROR, Map.of("step", Purpose.JUDGE.name(), "cause", kind.name()));
      fail(new ReviewFailure(ReviewFailure.Kind.LLM_FAILED, "stop reason " + r.stopReason(), job.usage));
      throw new LlmCallException(kind, "model stopped with " + r.stopReason());
    }

    // Exactly one submit_verdicts call with exactly one verdict per remaining finding.
    List<ToolResult> results = new ArrayList<>();
    Map<String, Decided> accepted = null;
    for (ContentBlock.ToolUse use : uses) {
      List<String> problems = accepted != null
          ? List.of("submit_verdicts was already called in this turn")
          : problems(use);
      if (problems.isEmpty()) {
        accepted = toDecisions(use.input());
        results.add(new ToolResult(use.id(), "recorded " + accepted.size() + " verdict(s)", false));
        trajectory.log(EventType.TOOL_CALL, Map.of("tool", use.name(), "isError", false,
            "result", "recorded " + accepted.size() + " verdict(s)", "input", use.input()));
      } else {
        results.add(new ToolResult(use.id(), "invalid input: " + String.join("; ", problems), true));
        trajectory.log(EventType.TOOL_CALL, Map.of("tool", use.name(), "isError", true,
            "result", String.join("; ", problems), "input", use.input()));
      }
    }
    if (accepted != null && results.stream().noneMatch(ToolResult::isError)) {
      job.decided.putAll(accepted);
      succeed();
      return this;
    }
    if (job.correctionUsed) {
      String why = uses.isEmpty() ? "the model ended its turn without submitting verdicts" : "verdicts still invalid";
      trajectory.log(EventType.ERROR, Map.of("step", Purpose.JUDGE.name(), "cause", "INVALID_OUTPUT: " + why));
      fail(new ReviewFailure(ReviewFailure.Kind.INVALID_OUTPUT, why, job.usage));
      return this;
    }
    job.correctionUsed = true;
    job.messages.add(r.asAssistantTurn());
    job.messages.add(new LlmMessage.User(uses.isEmpty() ? JudgePrompts.NO_CALL : JudgePrompts.CORRECTION, results));
    callModel();
    return this;
  }

  private List<String> problems(ContentBlock.ToolUse use) {
    if (!use.name().equals(JudgePrompts.SUBMIT_VERDICTS)) {
      return List.of("unknown tool " + use.name());
    }
    List<String> problems = new ArrayList<>(SchemaValidator.validate(job.tool.inputSchema(), use.input()));
    if (!problems.isEmpty()) {
      return problems;
    }
    Set<String> seen = new HashSet<>();
    for (JsonNode v : use.input().get("verdicts")) {
      String id = v.get("findingId").asText();
      if (!seen.add(id)) {
        problems.add("more than one verdict for " + id);
      }
    }
    for (Finding f : job.remaining) {
      if (!seen.contains(f.findingId())) {
        problems.add("no verdict for " + f.findingId());
      }
    }
    return problems;
  }

  private static Map<String, Decided> toDecisions(JsonNode input) {
    Map<String, Decided> out = new LinkedHashMap<>();
    for (JsonNode v : input.get("verdicts")) {
      out.put(v.get("findingId").asText(),
          new Decided(v.get("verdict").asText().equals("VERIFIED"), v.get("reason").asText(), "judge"));
    }
    return out;
  }

  /** One LLM_REQUEST per extra attempt a retrying client made, so LLM_REQUEST events equal calls made (FR-20). */
  private void logRetries(List<String> failures) {
    for (int i = 0; i < failures.size(); i++) {
      trajectory.log(EventType.LLM_REQUEST, Map.of(
          "purpose", Purpose.JUDGE.name(), "provider", llm.provider(), "model", llm.model(), "attempt", i + 2, "retryAfter", failures.get(i)));
    }
  }

  private void succeed() {
    Job done = job;
    job = null;
    Verify req = done.request;
    List<Finding> judged = new ArrayList<>();
    for (Finding f : req.findings()) {
      Decided d = done.decided.get(f.findingId());
      FindingStatus status;
      if (d.verified()) {
        status = FindingStatus.VERIFIED;
      } else if (f.origin() == Origin.RULE || req.lastRound()) {
        status = FindingStatus.UNVERIFIED;
      } else {
        status = FindingStatus.REJECTED;
      }
      Finding out = f.withVerdict(status, d.reason());
      judged.add(out);
      Map<String, Object> payload = new LinkedHashMap<>();
      payload.put("findingId", f.findingId());
      payload.put("verdict", d.verified() ? "VERIFIED" : "REJECTED");
      payload.put("status", status.name());
      payload.put("reason", d.reason());
      payload.put("by", d.by());
      payload.put("round", req.round());
      payload.put("final", status != FindingStatus.REJECTED);
      trajectory.log(EventType.VERDICT, payload);
    }
    req.replyTo().tell(StatusReply.success(new Verdicts(judged, done.usage)));
  }

  private void fail(ReviewFailure failure) {
    Job done = job;
    job = null;
    done.request.replyTo().tell(StatusReply.error(failure));
  }

  private record Decided(boolean verified, String reason, String by) {}

  /** One Verify in progress. Lives only inside this actor. */
  private static final class Job {
    final Verify request;
    final Map<String, Decided> decided = new LinkedHashMap<>();
    final List<Finding> remaining = new ArrayList<>();
    final List<LlmMessage> messages = new ArrayList<>();
    ToolDef tool;
    Usage usage = Usage.NONE;
    boolean correctionUsed;

    Job(Verify request) {
      this.request = request;
    }
  }
}

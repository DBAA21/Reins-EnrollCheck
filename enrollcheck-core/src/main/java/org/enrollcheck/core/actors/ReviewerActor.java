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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.enrollcheck.core.config.EnrollCheckSettings;
import org.enrollcheck.core.knowledge.NamedQuery;
import org.enrollcheck.core.knowledge.ScoredPassage;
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
import org.enrollcheck.core.model.Citation;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.api.model.Evidence;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.api.model.FindingType;
import org.enrollcheck.core.model.Origin;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.core.model.Usage;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.api.ExtractedDocument;
import org.enrollcheck.api.ExtractedField;
import org.enrollcheck.api.PacketFacts;
import org.enrollcheck.core.requirements.RuleEngine;
import org.enrollcheck.core.requirements.RuleResult;
import org.enrollcheck.core.util.Json;

/**
 * Runs Claude tool loops for one session, only through {@link LlmClient}: field extraction, then
 * finding proposals (FR-09). Tool inputs are validated against their JSON schema; invalid output gets
 * one corrective retry, then the request fails. Each request enforces the session's caps (NFR-06).
 *
 * <p>When an LLM call fails after the client's retries, the Reviewer first replies the error to the
 * requester and then throws, so supervision restarts it with backoff and clean state ({@link
 * #supervised}).
 */
public final class ReviewerActor extends AbstractBehavior<ReviewerActor.Command> {

  public sealed interface Command {}

  public record ExtractFields(Packet packet, Budget budget, Usage usedSoFar, ActorRef<StatusReply<Extraction>> replyTo)
      implements Command {}

  /**
   * {@code requirementIds} are the applicable requirements; the Reviewer may report only on these
   * (FR-05), and runs their deterministic checks with the {@code check_requirement} tool on {@code extracted}
   * (FR-11). {@code graphTools} adds the named graph queries as tools (configs 2 and 3).
   */
  public record ProposeFindings(
      Packet packet, Set<String> requirementIds, Map<String, ExtractedDocument> extracted,
      List<ScoredPassage> passages, boolean graphTools, Budget budget, Usage usedSoFar,
      ActorRef<StatusReply<Proposals>> replyTo)
      implements Command {
    /** Without graph tools. */
    public ProposeFindings(
        Packet packet, Set<String> requirementIds, Map<String, ExtractedDocument> extracted,
        List<ScoredPassage> passages, Budget budget, Usage usedSoFar, ActorRef<StatusReply<Proposals>> replyTo) {
      this(packet, requirementIds, extracted, passages, false, budget, usedSoFar, replyTo);
    }

    public ProposeFindings {
      if (requirementIds.isEmpty()) {
        throw new IllegalArgumentException("no applicable requirements: skip the proposal step instead");
      }
      requirementIds = Set.copyOf(requirementIds);
      extracted = Map.copyOf(extracted);
      passages = List.copyOf(passages);
    }
  }

  /**
   * Config 1 (SPEC section 9): one tool loop over the packet text and the requirement list, with
   * submit_findings as the only tool and every finding type allowed. No rules, retrieval or graph.
   */
  public record Baseline(Packet packet, Set<String> requirementIds, Budget budget, Usage usedSoFar,
      ActorRef<StatusReply<Proposals>> replyTo) implements Command {
    public Baseline {
      if (requirementIds.isEmpty()) {
        throw new IllegalArgumentException("no applicable requirements: skip the baseline step instead");
      }
      requirementIds = Set.copyOf(requirementIds);
    }
  }

  /**
   * FR-14: findings the Judge rejected, each with its {@code verdictReason}, go back for one revision
   * round. The reply's findings are the same ids: PROPOSED when revised, REJECTED when withdrawn.
   */
  public record Revise(Packet packet, Set<String> requirementIds, List<Finding> rejected, List<ScoredPassage> passages,
      Budget budget, Usage usedSoFar, ActorRef<StatusReply<Proposals>> replyTo) implements Command {
    public Revise {
      if (rejected.isEmpty()) {
        throw new IllegalArgumentException("nothing to revise");
      }
      requirementIds = Set.copyOf(requirementIds);
      rejected = List.copyOf(rejected);
      passages = List.copyOf(passages);
    }
  }

  private record LlmAnswered(LlmResponse response, Throwable error, long latencyMs) implements Command {}

  /** A search or graph tool call answered by the Retriever: {@code content} is the tool result text. */
  private record AskAnswered(String toolUseId, String tool, Map<String, Object> logged, String content, Throwable error)
      implements Command {}

  public record Extraction(Map<String, ExtractedDocument> documents, Usage usage) {
    public Extraction {
      documents = Map.copyOf(documents);
    }
  }

  /**
   * The Reviewer's findings: rule findings from its {@code check_requirement} calls, then its own. {@code
   * checkedRequirements} are the requirements it checked; the session runs the others itself (FR-11).
   */
  public record Proposals(List<Finding> findings, Usage usage, Set<String> checkedRequirements) {
    public Proposals {
      findings = List.copyOf(findings);
      checkedRequirements = Set.copyOf(checkedRequirements);
    }

    public Proposals(List<Finding> findings, Usage usage) {
      this(findings, usage, Set.of());
    }
  }

  /** The Reviewer wrapped in restart-with-backoff supervision for LLM call failures. */
  public static Behavior<Command> supervised(
      EnrollCheckPlugin plugin, LlmClient llm, ActorRef<RetrieverActor.Command> retriever,
      EnrollCheckSettings settings, Trajectory trajectory, Duration minBackoff) {
    return Behaviors.supervise(create(plugin, llm, retriever, settings, trajectory))
        .onFailure(LlmCallException.class,
            SupervisorStrategy.restartWithBackoff(minBackoff, minBackoff.multipliedBy(10), 0.2).withMaxRestarts(3));
  }

  public static Behavior<Command> create(
      EnrollCheckPlugin plugin, LlmClient llm, ActorRef<RetrieverActor.Command> retriever,
      EnrollCheckSettings settings, Trajectory trajectory) {
    return Behaviors.setup(ctx -> new ReviewerActor(ctx, plugin, llm, retriever, settings, trajectory));
  }

  private final EnrollCheckPlugin plugin;
  private final LlmClient llm;
  private final ActorRef<RetrieverActor.Command> retriever;
  private final EnrollCheckSettings settings;
  private final Trajectory trajectory;
  private Loop loop;

  private ReviewerActor(
      ActorContext<Command> ctx, EnrollCheckPlugin plugin, LlmClient llm, ActorRef<RetrieverActor.Command> retriever,
      EnrollCheckSettings settings, Trajectory trajectory) {
    super(ctx);
    this.plugin = plugin;
    this.llm = llm;
    this.retriever = retriever;
    this.settings = settings;
    this.trajectory = trajectory;
  }

  @Override
  public Receive<Command> createReceive() {
    return newReceiveBuilder()
        .onMessage(ExtractFields.class, this::onExtract)
        .onMessage(ProposeFindings.class, this::onPropose)
        .onMessage(Baseline.class, this::onBaseline)
        .onMessage(Revise.class, this::onRevise)
        .onMessage(LlmAnswered.class, this::onLlmAnswered)
        .onMessage(AskAnswered.class, this::onAskAnswered)
        .build();
  }

  // ---- requests ----------------------------------------------------------------------------

  private Behavior<Command> onExtract(ExtractFields m) {
    if (busy(m.replyTo())) {
      return this;
    }
    var docIds = m.packet().documentIds();
    loop = new Loop(Purpose.REVIEWER_EXTRACT, ReviewerPrompts.EXTRACT_SYSTEM,
        List.of(ReviewerTools.recordFields(plugin, docIds)), m.budget(), m.usedSoFar(), m.packet(),
        result -> m.replyTo().tell(StatusReply.success(new Extraction(result.extracted, result.usage))),
        err -> m.replyTo().tell(StatusReply.error(err)));
    loop.messages.add(LlmMessage.User.text(ReviewerPrompts.extractUser(plugin, m.packet())));
    callModel();
    return this;
  }

  private Behavior<Command> onPropose(ProposeFindings m) {
    if (busy(m.replyTo())) {
      return this;
    }
    var docIds = m.packet().documentIds();
    List<ToolDef> tools = new ArrayList<>();
    tools.add(ReviewerTools.checkRequirement(m.requirementIds()));
    tools.add(ReviewerTools.search(plugin));
    if (m.graphTools()) {
      tools.addAll(ReviewerTools.graphTools(plugin, m.requirementIds()));
    }
    tools.add(ReviewerTools.submit(plugin, docIds, m.requirementIds()));
    String system = m.graphTools() ? ReviewerPrompts.PROPOSE_SYSTEM + "\n" + ReviewerPrompts.GRAPH_TOOLS_NOTE
        : ReviewerPrompts.PROPOSE_SYSTEM;
    system = withPolicyNote(system);
    loop = new Loop(Purpose.REVIEWER_PROPOSE, system, tools, m.budget(), m.usedSoFar(), m.packet(),
        result -> {
          List<Finding> all = new ArrayList<>(result.ruleFindings);
          all.addAll(result.findings);
          m.replyTo().tell(StatusReply.success(new Proposals(all, result.usage, result.checked)));
        },
        err -> m.replyTo().tell(StatusReply.error(err)));
    loop.facts = new PacketFacts(m.packet(), m.extracted());
    loop.messages.add(LlmMessage.User.text(
        ReviewerPrompts.proposeUser(plugin, m.packet(), m.requirementIds(), m.extracted(), m.passages())));
    callModel();
    return this;
  }

  private Behavior<Command> onBaseline(Baseline m) {
    if (busy(m.replyTo())) {
      return this;
    }
    loop = new Loop(Purpose.BASELINE, ReviewerPrompts.BASELINE_SYSTEM,
        List.of(ReviewerTools.submit(plugin, m.packet().documentIds(), m.requirementIds(), ReviewerTools.BASELINE_TYPES)),
        m.budget(), m.usedSoFar(), m.packet(),
        result -> m.replyTo().tell(StatusReply.success(new Proposals(result.findings, result.usage))),
        err -> m.replyTo().tell(StatusReply.error(err)));
    loop.messages.add(LlmMessage.User.text(ReviewerPrompts.baselineUser(plugin, m.packet(), m.requirementIds())));
    callModel();
    return this;
  }

  private Behavior<Command> onRevise(Revise m) {
    if (busy(m.replyTo())) {
      return this;
    }
    var docIds = m.packet().documentIds();
    List<ToolDef> tools = new ArrayList<>();
    tools.add(ReviewerTools.search(plugin));
    tools.addAll(ReviewerTools.graphTools(plugin, m.requirementIds()));
    tools.add(ReviewerTools.submitRevisions(plugin, docIds, m.requirementIds(),
        m.rejected().stream().map(Finding::findingId).toList()));
    loop = new Loop(Purpose.REVIEWER_REVISE,
        withPolicyNote(ReviewerPrompts.REVISE_SYSTEM + "\n" + ReviewerPrompts.GRAPH_TOOLS_NOTE),
        tools, m.budget(), m.usedSoFar(), m.packet(),
        result -> m.replyTo().tell(StatusReply.success(new Proposals(result.findings, result.usage))),
        err -> m.replyTo().tell(StatusReply.error(err)));
    m.rejected().forEach(f -> loop.rejected.put(f.findingId(), f));
    loop.messages.add(LlmMessage.User.text(ReviewerPrompts.reviseUser(plugin, m.packet(), m.rejected(), m.passages())));
    callModel();
    return this;
  }

  private <T> boolean busy(ActorRef<StatusReply<T>> replyTo) {
    if (loop == null) {
      return false;
    }
    replyTo.tell(StatusReply.error(new ReviewFailure(ReviewFailure.Kind.BUSY, "a request is already in progress", Usage.NONE)));
    return true;
  }

  // ---- the tool loop -----------------------------------------------------------------------

  private void callModel() {
    String cap = loop.budget.exceededBy(loop.usedSoFar.plus(loop.usage));
    if (cap != null) {
      trajectory.log(EventType.BUDGET_EXCEEDED, Map.of("purpose", loop.purpose.name(), "cap", cap));
      fail(new ReviewFailure(ReviewFailure.Kind.BUDGET_EXCEEDED, "cap reached: " + cap, loop.usage));
      return;
    }
    var request = new LlmRequest(loop.purpose, loop.system, loop.messages, loop.tools, settings.maxTokens());
    trajectory.log(EventType.LLM_REQUEST, Map.of(
        "purpose", loop.purpose.name(), "provider", llm.provider(), "model", llm.model(), "messages", loop.messages.size(),
        "tools", loop.tools.stream().map(ToolDef::name).toList()));
    long start = System.nanoTime();
    getContext().pipeToSelf(llm.complete(request),
        (resp, err) -> new LlmAnswered(resp, err, (System.nanoTime() - start) / 1_000_000));
  }

  private Behavior<Command> onLlmAnswered(LlmAnswered m) {
    if (loop == null) {
      return this;
    }
    if (m.error() != null) {
      Throwable cause = m.error() instanceof java.util.concurrent.CompletionException && m.error().getCause() != null
          ? m.error().getCause() : m.error();
      trajectory.log(EventType.ERROR, Map.of("step", loop.purpose.name(), "cause", String.valueOf(cause)));
      LlmCallException lce = cause instanceof LlmCallException e
          ? e : new LlmCallException(LlmCallException.Kind.OTHER, String.valueOf(cause), cause);
      logRetries(lce.earlierFailures());
      fail(new ReviewFailure(ReviewFailure.Kind.LLM_FAILED, lce.getMessage(), loop.usage));
      throw lce;
    }
    LlmResponse r = m.response();
    logRetries(r.retriedFailures());
    double cost = settings.pricing().cost(r);
    loop.usage = loop.usage.plus(new Usage(1, 0, r.inputTokens(), r.outputTokens(), cost));
    trajectory.llm(EventType.LLM_RESPONSE, Map.of(
        "purpose", loop.purpose.name(), "model", r.model(), "stopReason", r.stopReason().name(),
        "costUsd", cost, "toolCalls", r.toolUses().stream().map(ContentBlock.ToolUse::name).toList()),
        m.latencyMs(), r.inputTokens(), r.outputTokens());

    if (r.stopReason() == StopReason.REFUSAL || r.stopReason() == StopReason.MAX_TOKENS) {
      var kind = r.stopReason() == StopReason.REFUSAL ? LlmCallException.Kind.REFUSAL : LlmCallException.Kind.TRUNCATED;
      trajectory.log(EventType.ERROR, Map.of("step", loop.purpose.name(), "cause", kind.name()));
      fail(new ReviewFailure(ReviewFailure.Kind.LLM_FAILED, "stop reason " + r.stopReason(), loop.usage));
      throw new LlmCallException(kind, "model stopped with " + r.stopReason());
    }

    loop.messages.add(r.asAssistantTurn());
    var uses = r.toolUses();
    loop.usage = loop.usage.plus(new Usage(0, uses.size(), 0, 0, 0));
    loop.pendingResults.clear();
    loop.invalidThisTurn = false;
    for (ContentBlock.ToolUse use : uses) {
      handleTool(use);
    }
    if (loop != null && loop.pendingAsks == 0) {
      continueLoop(uses.isEmpty());
    }
    return this;
  }

  /**
   * One LLM_REQUEST per extra attempt a retrying client made, so LLM_REQUEST events equal calls made
   * (FR-20). The first attempt was logged before the call.
   */
  private void logRetries(List<String> failures) {
    for (int i = 0; i < failures.size(); i++) {
      trajectory.log(EventType.LLM_REQUEST, Map.of(
          "purpose", loop.purpose.name(), "provider", llm.provider(), "model", llm.model(), "attempt", i + 2,
          "retryAfter", failures.get(i)));
    }
  }

  private void handleTool(ContentBlock.ToolUse use) {
    ToolDef def = loop.tools.stream().filter(t -> t.name().equals(use.name())).findFirst().orElse(null);
    if (def == null) {
      toolError(use, "unknown tool " + use.name());
      return;
    }
    List<String> problems = new ArrayList<>(SchemaValidator.validate(def.inputSchema(), use.input()));
    if (problems.isEmpty()) {
      problems.addAll(semanticProblems(use));
    }
    if (!problems.isEmpty()) {
      toolError(use, String.join("; ", problems));
      return;
    }
    switch (use.name()) {
      case ReviewerTools.RECORD_FIELDS -> {
        var doc = toExtracted(use.input());
        loop.extracted.put(doc.documentId(), doc);
        toolOk(use, "recorded " + doc.documentId());
      }
      case ReviewerTools.SUBMIT -> {
        loop.findings.addAll(toFindings(use.input()));
        loop.submitted = true;
        toolOk(use, "submitted " + use.input().get("findings").size() + " finding(s)");
      }
      case ReviewerTools.SUBMIT_REVISIONS -> {
        loop.findings.addAll(toRevisions(use.input()));
        loop.submitted = true;
        toolOk(use, "submitted " + use.input().get("revisions").size() + " revision(s)");
      }
      case ReviewerTools.CHECK -> checkRequirement(use);
      case ReviewerTools.SEARCH -> {
        String query = use.input().get("query").asText();
        int k = use.input().get("k").asInt();
        loop.pendingAsks++;
        getContext().askWithStatus(RetrieverActor.Passages.class, retriever, settings.retrieverTimeout(),
            replyTo -> new RetrieverActor.Search(query, k, replyTo),
            (res, err) -> new AskAnswered(use.id(), ReviewerTools.SEARCH, Map.of("query", query),
                res == null ? null : searchResult(res), err));
      }
      case ReviewerTools.MISSING_DOCUMENTS, ReviewerTools.REQUIREMENTS_FOR, ReviewerTools.CITATIONS_FOR -> {
        NamedQuery q = ReviewerTools.GRAPH_TOOLS.get(use.name());
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("pluginId", plugin.id());
        if (q.params().contains("packetId")) {
          params.put("packetId", loop.packet.packetId());
        }
        if (q.params().contains("requirementId")) {
          params.put("requirementId", use.input().get("requirementId").asText());
        }
        loop.pendingAsks++;
        getContext().askWithStatus(RetrieverActor.GraphRows.class, retriever, settings.retrieverTimeout(),
            replyTo -> new RetrieverActor.GraphQuery(q, params, replyTo),
            (res, err) -> new AskAnswered(use.id(), use.name(), Map.of("query", q.name()),
                res == null ? null : toJson(res.rows().stream().map(r -> r.values()).toList()), err));
      }
      default -> toolError(use, "unknown tool " + use.name());
    }
  }

  /**
   * FR-11: runs one requirement's standard checks and plugin rules in code, logs each RULE_RESULT, and keeps the
   * findings as code results (the model can't change or drop them). A second call for the same requirement
   * returns the first result. A rule that throws gives an error result; the requirement stays unchecked, so the
   * session runs it again and fails with the rule's error (FR-23).
   */
  private void checkRequirement(ContentBlock.ToolUse use) {
    String reqId = use.input().get("requirementId").asText();
    if (loop.checkResults.containsKey(reqId)) {
      toolOk(use, loop.checkResults.get(reqId));
      return;
    }
    List<RuleResult> results;
    try {
      results = new RuleEngine(plugin).runRequirement(loop.facts, reqId);
    } catch (RuntimeException e) {
      trajectory.log(EventType.ERROR, Map.of("step", "rules", "requirementId", reqId, "cause", String.valueOf(e)));
      loop.pendingResults.add(new ToolResult(use.id(), "the checks of " + reqId + " could not run", true));
      trajectory.log(EventType.TOOL_CALL, Map.of("tool", use.name(), "isError", true,
          "result", "the checks could not run", "input", use.input()));
      return;
    }
    var out = Json.mapper().createObjectNode().put("requirementId", reqId);
    var arr = out.putArray("checks");
    for (RuleResult r : results) {
      Map<String, Object> payload = new LinkedHashMap<>();
      payload.put("ruleId", r.ruleId());
      payload.put("requirementId", r.requirementId());
      payload.put("outcome", r.outcome().name());
      payload.put("findingIds", r.findings().stream().map(Finding::findingId).toList());
      if (!r.notes().isEmpty()) {
        payload.put("notes", r.notes());
      }
      payload.put("invokedBy", "reviewer");
      trajectory.as("rules").log(EventType.RULE_RESULT, payload);
      var c = arr.addObject().put("ruleId", r.ruleId()).put("outcome", r.outcome().name());
      r.notes().forEach(c.putArray("notes")::add);
      var fs = c.putArray("findings");
      for (Finding f : r.findings()) {
        fs.addObject().put("findingId", f.findingId()).put("type", f.type().name()).put("summary", f.summary())
            .put("description", f.description());
      }
      loop.ruleFindings.addAll(r.findings());
    }
    loop.checked.add(reqId);
    String text = out.toString();
    loop.checkResults.put(reqId, text);
    toolOk(use, text);
  }

  private List<String> semanticProblems(ContentBlock.ToolUse use) {
    if (use.name().equals(ReviewerTools.RECORD_FIELDS)) {
      String docId = use.input().get("documentId").asText();
      if (loop.extracted.containsKey(docId)) {
        return List.of("document " + docId + " was already recorded");
      }
    }
    if (use.name().equals(ReviewerTools.SUBMIT)) {
      if (loop.submitted) {
        return List.of("findings were already submitted");
      }
      List<String> problems = new ArrayList<>();
      int i = 0;
      for (JsonNode f : use.input().get("findings")) {
        for (JsonNode c : f.get("citations")) {
          if (plugin.corpus().passage(c.asText()).isEmpty()) {
            problems.add("findings[" + i + "]: citation " + c.asText() + " is not a chunkId of this corpus");
          }
        }
        if (!f.get("type").asText().equals(FindingType.MISSING.name()) && f.get("evidence").isEmpty()) {
          problems.add("findings[" + i + "]: a " + f.get("type").asText() + " finding needs at least one evidence quote");
        }
        i++;
      }
      return problems;
    }
    if (use.name().equals(ReviewerTools.SUBMIT_REVISIONS)) {
      if (loop.submitted) {
        return List.of("revisions were already submitted");
      }
      List<String> problems = new ArrayList<>();
      Set<String> seen = new java.util.HashSet<>();
      for (JsonNode r : use.input().get("revisions")) {
        String id = r.get("findingId").asText();
        if (!seen.add(id)) {
          problems.add("more than one entry for " + id);
        }
        if (r.get("decision").asText().equals("revise")) {
          JsonNode f = r.get("finding");
          if (f == null || f.isNull()) {
            problems.add(id + ": a revision needs the corrected finding");
            continue;
          }
          for (JsonNode c : f.get("citations")) {
            if (plugin.corpus().passage(c.asText()).isEmpty()) {
              problems.add(id + ": citation " + c.asText() + " is not a chunkId of this corpus");
            }
          }
        }
      }
      loop.rejected.keySet().stream().filter(id -> !seen.contains(id))
          .forEach(id -> problems.add("no entry for " + id));
      return problems;
    }
    return List.of();
  }

  /**
   * A search or graph answer. A failed or timed-out ask becomes an error tool result, so the model can
   * go on without it; it does not fail the step.
   */
  private Behavior<Command> onAskAnswered(AskAnswered m) {
    if (loop == null) {
      return this;
    }
    loop.pendingAsks--;
    Map<String, Object> logged = new LinkedHashMap<>(m.logged());
    logged.put("tool", m.tool());
    if (m.error() != null) {
      loop.pendingResults.add(new ToolResult(m.toolUseId(), m.tool() + " failed: " + m.error().getMessage(), true));
      logged.put("isError", true);
      logged.put("cause", String.valueOf(m.error()));
    } else {
      loop.pendingResults.add(new ToolResult(m.toolUseId(), m.content(), false));
      logged.put("isError", false);
      logged.put("result", m.content());
    }
    trajectory.log(EventType.TOOL_CALL, logged);
    if (loop.pendingAsks == 0) {
      continueLoop(false);
    }
    return this;
  }

  /** KL-03: the policy note joins the system prompt only when the session has organization policies. */
  private String withPolicyNote(String system) {
    return org.enrollcheck.core.plugin.ScopedPlugin.hasPolicies(plugin) ? system + "\n" + ReviewerPrompts.POLICY_NOTE
        : system;
  }

  /**
   * A regulation hit is chunkId, section and text, as before; an organization policy hit also says scope ORG, and its
   * text is escaped, delimited and capped like in the prompts (KL-03).
   */
  private static String searchResult(RetrieverActor.Passages res) {
    return toJson(res.hits().stream().map(h -> {
      var p = h.passage();
      if (org.enrollcheck.core.knowledge.PassageScope.of(p.chunkId())
          == org.enrollcheck.core.knowledge.PassageScope.SHARED) {
        return Map.<String, Object>of("chunkId", p.chunkId(), "section", p.section(), "text", p.text());
      }
      Map<String, Object> policy = new LinkedHashMap<>();
      policy.put("chunkId", p.chunkId());
      policy.put("scope", "ORG");
      policy.put("section", ReviewerPrompts.escape(p.section()));
      policy.put("text", ReviewerPrompts.policyBlock(p.chunkId(), p.section(), p.text()));
      return policy;
    }).toList());
  }

  /** After a turn: finish, retry once with a correction, fail, or call the model again. */
  private void continueLoop(boolean noToolCalls) {
    if (loop.isComplete()) {
      succeed();
      return;
    }
    boolean needsCorrection = loop.invalidThisTurn || noToolCalls;
    if (needsCorrection) {
      if (loop.correctionUsed) {
        String why = noToolCalls ? "the model ended its turn without finishing" : "tool input still invalid";
        trajectory.log(EventType.ERROR, Map.of("step", loop.purpose.name(), "cause", "INVALID_OUTPUT: " + why));
        fail(new ReviewFailure(ReviewFailure.Kind.INVALID_OUTPUT, why, loop.usage));
        return;
      }
      loop.correctionUsed = true;
    }
    String text = null;
    if (noToolCalls) {
      text = loop.missingWorkHint();
    } else if (needsCorrection) {
      text = ReviewerPrompts.CORRECTION;
    }
    loop.messages.add(new LlmMessage.User(text, loop.pendingResults));
    loop.pendingResults.clear();
    callModel();
  }

  private void toolOk(ContentBlock.ToolUse use, String summary) {
    loop.pendingResults.add(new ToolResult(use.id(), summary, false));
    trajectory.log(EventType.TOOL_CALL, Map.of("tool", use.name(), "isError", false, "result", summary, "input", use.input()));
  }

  private void toolError(ContentBlock.ToolUse use, String problem) {
    loop.invalidThisTurn = true;
    loop.pendingResults.add(new ToolResult(use.id(), "invalid input: " + problem, true));
    trajectory.log(EventType.TOOL_CALL, Map.of("tool", use.name(), "isError", true, "result", problem, "input", use.input()));
  }

  private void succeed() {
    Loop done = loop;
    loop = null;
    done.onSuccess.accept(done);
  }

  private void fail(ReviewFailure failure) {
    Loop done = loop;
    loop = null;
    if (done.purpose == Purpose.REVIEWER_PROPOSE && !done.checked.isEmpty()) {
      // The session keeps these code results and checks only the rest (FR-23, no second RULE_RESULT).
      failure = failure.withPartial(new Proposals(done.ruleFindings, Usage.NONE, done.checked));
    }
    done.onFailure.accept(failure);
  }

  // ---- converting tool input ----------------------------------------------------------------

  private static ExtractedDocument toExtracted(JsonNode in) {
    Map<String, ExtractedField> fields = new LinkedHashMap<>();
    for (JsonNode f : in.get("fields")) {
      fields.put(f.get("name").asText(), new ExtractedField(
          textOrNull(f.get("value")), f.get("page").isNull() ? null : f.get("page").asInt(), textOrNull(f.get("quote"))));
    }
    return new ExtractedDocument(in.get("documentId").asText(), in.get("documentType").asText(), fields);
  }

  private List<Finding> toFindings(JsonNode in) {
    List<Finding> out = new ArrayList<>();
    for (JsonNode f : in.get("findings")) {
      String reqId = f.get("requirementId").asText();
      FindingType type = FindingType.valueOf(f.get("type").asText());
      List<Evidence> evidence = new ArrayList<>();
      for (JsonNode e : f.get("evidence")) {
        evidence.add(Evidence.quote(e.get("documentId").asText(), e.get("page").asInt(), e.get("quote").asText()));
      }
      if (type == FindingType.MISSING && evidence.isEmpty()) {
        // SPEC section 2: a MISSING finding without a quote rests on the packet's document list. With a quote
        // (content missing from a document that is there, e.g. a blank section) the quote is kept.
        evidence.add(Evidence.absence(loop.packet.documentIds()));
      }
      List<Citation> citations = new ArrayList<>();
      for (JsonNode c : f.get("citations")) {
        var p = plugin.corpus().passage(c.asText()).orElseThrow();
        citations.add(new Citation("llm:" + reqId, p.chunkId(), p.section()));
      }
      out.add(new Finding("llm#" + (out.size() + 1), reqId, null, type,
          Origin.LLM, f.get("summary").asText(), f.get("description").asText(), evidence, citations,
          FindingStatus.PROPOSED, null));
    }
    return out;
  }

  /** FR-14: revised findings keep their id and requirement and are PROPOSED again; withdrawn ones end REJECTED. */
  private List<Finding> toRevisions(JsonNode in) {
    List<Finding> out = new ArrayList<>();
    for (JsonNode r : in.get("revisions")) {
      Finding original = loop.rejected.get(r.get("findingId").asText());
      if (r.get("decision").asText().equals("withdraw")) {
        out.add(original.withVerdict(FindingStatus.REJECTED,
            "withdrawn by the reviewer; second check: " + original.verdictReason()));
        continue;
      }
      JsonNode f = r.get("finding");
      List<Evidence> evidence = new ArrayList<>();
      for (JsonNode e : f.get("evidence")) {
        evidence.add(Evidence.quote(e.get("documentId").asText(), e.get("page").asInt(), e.get("quote").asText()));
      }
      List<Citation> citations = new ArrayList<>();
      for (JsonNode c : f.get("citations")) {
        var p = plugin.corpus().passage(c.asText()).orElseThrow();
        citations.add(new Citation("llm:" + original.requirementId(), p.chunkId(), p.section()));
      }
      out.add(new Finding(original.findingId(), original.requirementId(), null, FindingType.valueOf(f.get("type").asText()),
          Origin.LLM, f.get("summary").asText(), f.get("description").asText(), evidence, citations,
          FindingStatus.PROPOSED, null));
    }
    return out;
  }

  private static String textOrNull(JsonNode n) {
    return n == null || n.isNull() ? null : n.asText();
  }

  private static String toJson(Object o) {
    try {
      return Json.mapper().writeValueAsString(o);
    } catch (Exception e) {
      return String.valueOf(o);
    }
  }

  /** The state of one request's tool loop. Lives only inside this actor. */
  private static final class Loop {
    final Purpose purpose;
    final String system;
    final List<ToolDef> tools;
    final Budget budget;
    final Usage usedSoFar;
    final Packet packet;
    final java.util.function.Consumer<Loop> onSuccess;
    final java.util.function.Consumer<ReviewFailure> onFailure;
    final List<LlmMessage> messages = new ArrayList<>();
    final List<ToolResult> pendingResults = new ArrayList<>();
    final Map<String, ExtractedDocument> extracted = new LinkedHashMap<>();
    final List<Finding> findings = new ArrayList<>();
    /** Revise only: the rejected findings, by id. */
    final Map<String, Finding> rejected = new LinkedHashMap<>();
    /** Propose only (FR-11): the facts the checks run on, the findings they produced, what was checked. */
    PacketFacts facts;
    final List<Finding> ruleFindings = new ArrayList<>();
    final Set<String> checked = new java.util.LinkedHashSet<>();
    final Map<String, String> checkResults = new LinkedHashMap<>();
    Usage usage = Usage.NONE;
    /** Search and graph asks still out for the current turn. */
    int pendingAsks;
    boolean submitted;
    boolean correctionUsed;
    boolean invalidThisTurn;

    Loop(Purpose purpose, String system, List<ToolDef> tools, Budget budget, Usage usedSoFar, Packet packet,
        java.util.function.Consumer<Loop> onSuccess, java.util.function.Consumer<ReviewFailure> onFailure) {
      this.purpose = purpose;
      this.system = system;
      this.tools = tools;
      this.budget = budget;
      this.usedSoFar = usedSoFar;
      this.packet = packet;
      this.onSuccess = onSuccess;
      this.onFailure = onFailure;
    }

    boolean isComplete() {
      return switch (purpose) {
        case REVIEWER_EXTRACT -> extracted.keySet().containsAll(packet.documentIds());
        case REVIEWER_PROPOSE, REVIEWER_REVISE, BASELINE -> submitted;
        default -> false;
      };
    }

    String missingWorkHint() {
      if (purpose == Purpose.REVIEWER_EXTRACT) {
        var missing = packet.documentIds().stream().filter(id -> !extracted.containsKey(id)).toList();
        return "You have not recorded these documents yet: " + missing + ". Call record_document_fields for each. "
            + "This is the only retry.";
      }
      if (purpose == Purpose.REVIEWER_REVISE) {
        return "You have not called submit_revisions yet. Call it once now, with one entry per rejected finding id. "
            + "This is the only retry.";
      }
      return "You have not called submit_findings yet. Call it once now. This is the only retry.";
    }
  }
}

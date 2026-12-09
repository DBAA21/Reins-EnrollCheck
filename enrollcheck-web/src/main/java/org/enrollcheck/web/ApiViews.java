package org.enrollcheck.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.enrollcheck.api.ApplicantField;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.api.Requirement;
import org.enrollcheck.api.model.Evidence;
import org.enrollcheck.api.model.FindingType;
import org.enrollcheck.core.knowledge.PassageScope;
import org.enrollcheck.core.knowledge.PluginGraph;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.Citation;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.core.model.ReviewReport;

/**
 * The REST API's JSON shapes (SPEC section 4). They follow the staff frontend's {@code src/api/types.ts} field for
 * field, so its mock client can be swapped for HTTP. Optional fields are left out when empty; fields that the
 * frontend declares as {@code T | null} are always sent. Every label staff see comes from the plugin (UI-11); these
 * views add no domain words.
 */
public final class ApiViews {

  private ApiViews() {}

  /** Finding types where the applicant must provide something (DESIGN.md: danger tone). */
  private static final Set<FindingType> APPLICANT_ACTS =
      Set.of(FindingType.MISSING, FindingType.EXPIRED, FindingType.UNSIGNED);

  // ---- GET /api/plugins

  public record Option(String value, String label) {}

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record Field(String id, String label, String type, boolean required, List<Option> options,
      String sensitive) {}

  public record DocumentType(String id, String label) {}

  public record UploadRules(List<String> accept, long maxBytes) {}

  /** {@code applicantRole}: the plugin's word for the person who provides the documents; left out when it has none. */
  public record Plugin(String id, String displayName, String shortName,
      @JsonInclude(JsonInclude.Include.NON_NULL) String applicantRole, List<Field> applicantFields,
      List<DocumentType> documentTypes, UploadRules upload) {}

  public static Plugin plugin(EnrollCheckPlugin p, WebSettings web) {
    var set = p.requirements();
    List<Field> fields = set.applicantFields().stream().map(f -> field(f, p)).toList();
    List<DocumentType> types = set.documentTypes().stream().map(t -> new DocumentType(t.id(), t.label())).toList();
    return new Plugin(p.id(), set.displayName(), set.displayName(), set.applicantRole(), fields, types,
        new UploadRules(web.accept(), web.maxFileBytes()));
  }

  private static Field field(ApplicantField f, EnrollCheckPlugin p) {
    List<Option> options = f.type() == ApplicantField.Type.CHOICE
        ? f.options().stream().map(o -> new Option(o, o)).toList() : null;
    return new Field(f.id(), f.label(), f.type().name().toLowerCase(Locale.ROOT), f.required(), options,
        sensitive(f.id(), p));
  }

  /** FR-29: "ssn", "dob" or "health" when the plugin marks the field; null otherwise. */
  static String sensitive(String fieldId, EnrollCheckPlugin p) {
    return p.requirements().sensitivity(fieldId).map(k -> k.name().toLowerCase(Locale.ROOT)).orElse(null);
  }

  // ---- GET /api/packets

  public record PacketSummary(String packetId, String pluginId, String applicantName, PacketStatus status,
      int needsApplicant, int needsStaff, Instant createdAt) {}

  public static PacketSummary summary(StoredPacket s, Optional<ReviewReport> report, Optional<EnrollCheckPlugin> p) {
    return summary(s, report.map(ReviewReport::findings).orElse(List.of()), p);
  }

  public static PacketSummary summary(StoredPacket s, List<Finding> findings, Optional<EnrollCheckPlugin> p) {
    int staff = 0;
    for (Finding f : findings) {
      boolean applicantActs = f.status() == FindingStatus.VERIFIED && APPLICANT_ACTS.contains(f.type());
      if (!applicantActs && (f.status() == FindingStatus.VERIFIED || f.status() == FindingStatus.UNVERIFIED)) {
        staff++;
      }
    }
    return new PacketSummary(s.packetId(), s.pluginId(), applicantName(s, p), s.status(), documentsNeeded(findings),
        staff, s.createdAt());
  }

  /**
   * DESIGN.md pattern a (demo polish round 2): how many distinct documents the applicant has to provide, by the same
   * rule as the packet page ({@code lib/labels.ts} neededDocumentKey). Two requirements that report the same missing
   * document (a checklist requirement and an organization's added one for the same document type) count once: a
   * MISSING finding names its document only in its summary, so the summary is the key; any other finding the
   * applicant acts on is about the document its evidence points at.
   */
  static int documentsNeeded(List<Finding> findings) {
    Set<String> keys = new java.util.HashSet<>();
    for (Finding f : findings) {
      if (f.status() != FindingStatus.VERIFIED || !APPLICANT_ACTS.contains(f.type())) {
        continue;
      }
      String documentId = f.evidence().stream().map(Evidence::documentId).filter(d -> d != null).findFirst()
          .orElse(null);
      keys.add(f.type() == FindingType.MISSING || documentId == null ? "missing:" + norm(f.summary())
          : "doc:" + documentId);
    }
    return keys.size();
  }

  /** As {@code lib/labels.ts} norm: trimmed, single spaces, no final period, lower case. */
  private static String norm(String s) {
    return s.strip().replaceAll("\\s+", " ").replaceAll("\\.$", "").toLowerCase(Locale.ROOT);
  }

  /** The first text field of the plugin's form names the applicant (a domain-free rule; empty if there is none). */
  static String applicantName(StoredPacket s, Optional<EnrollCheckPlugin> p) {
    return p.flatMap(plugin -> plugin.requirements().applicantFields().stream()
            .filter(f -> f.type() == ApplicantField.Type.TEXT).findFirst())
        .map(f -> s.applicant().getOrDefault(f.id(), ""))
        .orElse("");
  }

  // ---- GET /api/packets/{id}

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record ApplicantValue(String fieldId, String label, String value, String sensitive) {}

  public record PacketDocument(String documentId, String typeId, String label, String fileName, int pages) {}

  /** UI-14: {@code scope} SHARED (the checklist's regulation) or ORG (the organization's own policy). */
  public record CitationView(String ruleId, String ruleName, String chunkId, String sectionLabel, boolean resolves,
      String scope) {}

  /**
   * Which organization policy chunkIds resolve in the signed-in organization's views (review finding 4); built by
   * KnowledgeRepository. {@link #NONE}: none do.
   */
  @FunctionalInterface
  public interface PolicyCitations {
    PolicyCitations NONE = chunkId -> false;

    boolean owns(String chunkId);
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record EvidenceView(
      @JsonInclude(JsonInclude.Include.ALWAYS) String documentId,
      @JsonInclude(JsonInclude.Include.ALWAYS) Integer page,
      String quote, String field, List<String> packetDocuments, String sensitive) {}

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record FindingView(String findingId, String requirementId, FindingType type, FindingStatus status,
      String summary, @JsonInclude(JsonInclude.Include.ALWAYS) String documentId, List<CitationView> citations,
      List<EvidenceView> evidence,
      String verdictReason, boolean supported, String reviewedBy, String dismissedBy, String dismissReason) {}

  public record RequirementResult(String requirementId, String name, String status, List<String> findingIds,
      List<String> documentIds) {}

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record ActionView(String actionId, String packetId, String pluginId, String applicantName,
      String actionType, String recipientRole, String recipientName, String recipientEmail, String subject,
      String body, List<String> findingIds, String status, Instant createdAt, int approvalReminders,
      int maxApprovalReminders, Instant escalatesAt, String decidedBy, Instant decidedAt, String reason,
      String outboxFile, Boolean hidesSensitive, String editedBy, String staffNote, String decisionNote,
      List<FindingLabel> findingLabels) {

    /** Without the demo-polish fields (staff note, decision note, issue labels). */
    public ActionView(String actionId, String packetId, String pluginId, String applicantName, String actionType,
        String recipientRole, String recipientName, String recipientEmail, String subject, String body,
        List<String> findingIds, String status, Instant createdAt, int approvalReminders, int maxApprovalReminders,
        Instant escalatesAt, String decidedBy, Instant decidedAt, String reason, String outboxFile,
        Boolean hidesSensitive, String editedBy) {
      this(actionId, packetId, pluginId, applicantName, actionType, recipientRole, recipientName, recipientEmail,
          subject, body, findingIds, status, createdAt, approvalReminders, maxApprovalReminders, escalatesAt,
          decidedBy, decidedAt, reason, outboxFile, hidesSensitive, editedBy, null, null, null);
    }

    /**
     * Demo polish P1: shown to staff next to the draft, never part of it (the body is the email exactly as it will be
     * saved to the outbox). Round 2: it names no role, so it holds for an escalated request too, where only an admin
     * may decide (the decision note says so).
     */
    static final String STAFF_NOTE =
        "This is a draft for review. Nothing is saved to the outbox until it is approved.";

    /**
     * Demo polish P2 (DESIGN.md pattern d and h): why an escalated request is waiting, in one plain sentence. The raw
     * reason stays in {@code reason} and in the audit log.
     */
    static String escalationNote(int reminders) {
      return "No decision after " + reminders + " approval reminder" + (reminders == 1 ? "" : "s")
          + ". An admin needs to decide.";
    }

    /**
     * Demo polish P2: the issues this request is based on, by their plain summary ({@code findingIds} order; masked
     * like the issue list), so a page can name them without showing ids. Ids not among {@code findings} are left out.
     */
    ActionView labelled(List<Finding> findings, SensitiveValues sv) {
      Map<String, Finding> byId = new java.util.HashMap<>();
      findings.forEach(f -> byId.putIfAbsent(f.findingId(), f));
      List<FindingLabel> labels = findingIds.stream().filter(byId::containsKey)
          .map(id -> new FindingLabel(id, sv.mask(byId.get(id).summary()))).toList();
      return new ActionView(actionId, packetId, pluginId, applicantName, actionType, recipientRole, recipientName,
          recipientEmail, subject, body, findingIds, status, createdAt, approvalReminders, maxApprovalReminders,
          escalatesAt, decidedBy, decidedAt, reason, outboxFile, hidesSensitive, editedBy, staffNote, decisionNote,
          labels);
    }

    /**
     * The subject line and the recipient's name, from the plugin's action type (api 1.4): {@code {{packetId}}} and
     * {@code {{<applicant field id>}}} in its subject template are filled in. Empty when the plugin gives none.
     */
    ActionView addressed(EnrollCheckPlugin p, StoredPacket s) {
      var type = p.actionsRequiringApproval().stream().filter(t -> t.id().equals(actionType)).findFirst();
      String newSubject = type.map(t -> t.subjectTemplate()).map(t -> fill(t, s)).orElse("");
      String newName = type.map(t -> t.recipientNameField()).map(f -> s.applicant().getOrDefault(f, ""))
          .orElse("");
      return new ActionView(actionId, packetId, pluginId, applicantName, actionType, recipientRole, newName,
          recipientEmail, newSubject, body, findingIds, status, createdAt, approvalReminders, maxApprovalReminders,
          escalatesAt, decidedBy, decidedAt, reason, outboxFile, hidesSensitive, editedBy, staffNote, decisionNote,
          findingLabels);
    }

    private static String fill(String template, StoredPacket s) {
      String out = template.replace("{{packetId}}", s.packetId());
      for (var e : s.applicant().entrySet()) {
        out = out.replace("{{" + e.getKey() + "}}", e.getValue());
      }
      return out.replaceAll("\\{\\{[^}]*\\}\\}", "").strip();
    }

    /** DESIGN.md pattern d: the draft holds a sensitive value, so the page hides it until revealed. */
    ActionView flagged(SensitiveValues sv) {
      return new ActionView(actionId, packetId, pluginId, applicantName, actionType, recipientRole, recipientName,
          recipientEmail, subject, body, findingIds, status, createdAt, approvalReminders, maxApprovalReminders,
          escalatesAt, decidedBy, decidedAt, reason, outboxFile,
          sv.in(body).isPresent() || sv.in(subject).isPresent() ? Boolean.TRUE : null, editedBy, staffNote,
          decisionNote, findingLabels);
    }
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record PacketView(String packetId, String pluginId, String applicantName, PacketStatus status,
      int needsApplicant, int needsStaff, Instant createdAt,
      @JsonInclude(JsonInclude.Include.ALWAYS) String sessionId, String asOfDate,
      List<ApplicantValue> applicant, List<PacketDocument> documents, List<RequirementResult> requirements,
      List<FindingView> findings, List<ActionView> actions, String phase, Instant reviewStartedAt, String error,
      String rerunOf) {}

  public static PacketView packet(StoredPacket s, Optional<ReviewReport> report, EnrollCheckPlugin p,
      int maxReminders, Optional<String> livePhase) {
    return packet(s, report, p, maxReminders, livePhase, List.of(), List.of(), List.of());
  }

  /**
   * {@code waiting} and {@code interim}: the packet's actions waiting for a decision and its findings so far, shown
   * while its review has no report yet.
   */
  public static PacketView packet(StoredPacket s, Optional<ReviewReport> report, EnrollCheckPlugin p,
      int maxReminders, Optional<String> livePhase, List<ActionView> waiting, List<Finding> interim,
      List<Annotation> marks) {
    return packet(s, report, p, maxReminders, livePhase, waiting, interim, marks, Map.of());
  }

  public static PacketView packet(StoredPacket s, Optional<ReviewReport> report, EnrollCheckPlugin p,
      int maxReminders, Optional<String> livePhase, List<ActionView> waiting, List<Finding> interim,
      List<Annotation> marks, Map<String, PacketRepository.Decided> decisions) {
    return packet(s, report, p, maxReminders, livePhase, waiting, interim, marks, decisions, SensitiveValues.NONE);
  }

  /** {@code sv}: the packet's sensitive values (FR-29), masked or flagged in what this view shows. */
  public static PacketView packet(StoredPacket s, Optional<ReviewReport> report, EnrollCheckPlugin p,
      int maxReminders, Optional<String> livePhase, List<ActionView> waiting, List<Finding> interim,
      List<Annotation> marks, Map<String, PacketRepository.Decided> decisions, SensitiveValues sv) {
    return packet(s, report, p, maxReminders, livePhase, waiting, interim, marks, decisions, sv, PolicyCitations.NONE,
        List.of());
  }

  /** {@code own}: which organization policy citations resolve for the signed-in organization (KL-03, UI-14). */
  public static PacketView packet(StoredPacket s, Optional<ReviewReport> report, EnrollCheckPlugin p,
      int maxReminders, Optional<String> livePhase, List<ActionView> waiting, List<Finding> interim,
      List<Annotation> marks, Map<String, PacketRepository.Decided> decisions, SensitiveValues sv,
      PolicyCitations own) {
    return packet(s, report, p, maxReminders, livePhase, waiting, interim, marks, decisions, sv, own, List.of());
  }

  /**
   * {@code stored}: the packet's actions as its stored approval requests show them now (hand-off mode, review
   * finding 7); when there are any, they replace the report's frozen copy.
   */
  public static PacketView packet(StoredPacket s, Optional<ReviewReport> report, EnrollCheckPlugin p,
      int maxReminders, Optional<String> livePhase, List<ActionView> waiting, List<Finding> interim,
      List<Annotation> marks, Map<String, PacketRepository.Decided> decisions, SensitiveValues sv,
      List<ActionView> stored) {
    return packet(s, report, p, maxReminders, livePhase, waiting, interim, marks, decisions, sv, PolicyCitations.NONE,
        stored);
  }

  /** Both: the organization's own policy citations and the stored approval requests. */
  public static PacketView packet(StoredPacket s, Optional<ReviewReport> report, EnrollCheckPlugin p,
      int maxReminders, Optional<String> livePhase, List<ActionView> waiting, List<Finding> interim,
      List<Annotation> marks, Map<String, PacketRepository.Decided> decisions, SensitiveValues sv,
      PolicyCitations own, List<ActionView> stored) {
    List<Finding> findings = report.map(ReviewReport::findings).orElse(interim);
    List<Finding> counted = notDismissed(findings, marks);
    PacketSummary sum = summary(s, counted, Optional.of(p));
    var set = p.requirements();
    List<ApplicantValue> applicant = new ArrayList<>();
    for (ApplicantField f : set.applicantFields()) {
      String v = s.applicant().get(f.id());
      if (v != null) {
        applicant.add(new ApplicantValue(f.id(), f.label(), v, sensitive(f.id(), p)));
      }
    }
    List<PacketDocument> docs = s.documents().stream().map(d -> new PacketDocument(d.documentId(), d.typeId(),
        set.documentType(d.typeId()).map(t -> t.label()).orElse(null), d.fileName(), d.pages())).toList();
    List<FindingView> findingViews = findings.stream().map(f -> finding(f, p, marks, sv, own)).toList();
    List<RequirementResult> reqs = set.requirements().stream().map(r -> requirement(r, s, counted)).toList();
    String email = set.applicantFields().stream().filter(f -> f.type() == ApplicantField.Type.EMAIL).findFirst()
        .map(f -> s.applicant().getOrDefault(f.id(), "")).orElse("");
    Instant created = report.map(ReviewReport::finishedAt).orElse(s.createdAt());
    List<ActionView> actions = report.isPresent() && !stored.isEmpty()
        ? stored.stream().filter(a -> !a.status().equals(WITHDRAWN))
            .map(a -> a.addressed(p, s).flagged(sv).labelled(findings, sv)).toList()
        : report.isPresent()
        ? report.get().actions().stream().map(a -> action(a, s, sum.applicantName(), email, created, 0, maxReminders,
            null, decisions.get(a.actionId())).addressed(p, s).flagged(sv).labelled(findings, sv)).toList()
        : waiting.stream().map(a -> a.addressed(p, s).flagged(sv).labelled(findings, sv)).toList();
    return new PacketView(sum.packetId(), sum.pluginId(), sum.applicantName(), sum.status(), sum.needsApplicant(),
        sum.needsStaff(), sum.createdAt(), s.sessionId(), s.asOfDate().toString(), applicant, docs, reqs,
        findingViews, actions, report.isEmpty() && !ReviewPhases.isFinal(phase(s.status()))
            ? livePhase.orElse(phase(s.status())) : phase(s.status()), s.reviewStartedAt(), s.error(), s.rerunOf());
  }

  /** UI-04's plain phase from the packet status; while reviewing, the live phase (PacketProgress) wins. */
  static String phase(PacketStatus status) {
    return switch (status) {
      case UPLOADED, REVIEWING -> "READING";
      case NEEDS_APPROVAL -> "PREPARING";
      case DONE -> "DONE";
      case FAILED -> "FAILED";
    };
  }

  /**
   * FR-28: a citation resolves when its rule checks the finding's requirement (or it is the Reviewer's own) and its
   * passage is in the plugin's corpus, as in the core's code pre-check.
   */
  static boolean resolves(Citation c, Finding f, EnrollCheckPlugin p) {
    return resolves(c, f, p, PolicyCitations.NONE);
  }

  /**
   * As above; an organization policy passage (KL-03) resolves when it is the signed-in organization's own ({@code
   * own}), since the plugin's corpus never holds one.
   */
  static boolean resolves(Citation c, Finding f, EnrollCheckPlugin p, PolicyCitations own) {
    var req = p.requirements().requirement(f.requirementId());
    boolean rule = req.isPresent() && (c.ruleId().equals("llm:" + f.requirementId())
        || PluginGraph.ruleIds(p, req.get()).contains(c.ruleId()));
    boolean passage = PassageScope.isPolicy(c.chunkId()) ? own.owns(c.chunkId())
        : p.corpus().passage(c.chunkId()).isPresent();
    return rule && passage;
  }

  /** Every citation resolves, and there is at least one (FR-10, FR-28). */
  static boolean supported(Finding f, EnrollCheckPlugin p) {
    return supported(f, p, PolicyCitations.NONE);
  }

  static boolean supported(Finding f, EnrollCheckPlugin p, PolicyCitations own) {
    return !f.citations().isEmpty() && f.citations().stream().allMatch(c -> resolves(c, f, p, own));
  }

  private static FindingView finding(Finding f, EnrollCheckPlugin p, List<Annotation> marks, SensitiveValues sv,
      PolicyCitations own) {
    String ruleName = p.requirements().requirement(f.requirementId()).map(Requirement::description)
        .orElse(f.requirementId());
    List<CitationView> citations = f.citations().stream().map(c -> new CitationView(c.ruleId(), ruleName,
        c.chunkId(), c.section(), resolves(c, f, p, own), PassageScope.of(c.chunkId()).name())).toList();
    Annotation reviewed = mark(marks, Annotation.Kind.REVIEWED, f.findingId());
    Annotation dismissed = mark(marks, Annotation.Kind.DISMISSED, f.findingId());
    List<EvidenceView> evidence = f.evidence().stream().map(e -> evidence(e, p, sv)).toList();
    String documentId = f.evidence().stream().map(Evidence::documentId).filter(d -> d != null).findFirst()
        .orElse(null);
    return new FindingView(f.findingId(), f.requirementId(), f.type(), f.status(), sv.mask(f.summary()), documentId,
        citations, evidence, sv.mask(f.verdictReason()), supported(f, p, own), reviewed == null ? null : reviewed.user(),
        dismissed == null ? null : dismissed.user(), dismissed == null ? null : dismissed.reason());
  }

  private static Annotation mark(List<Annotation> marks, Annotation.Kind kind, String findingId) {
    return marks.stream().filter(a -> a.kind() == kind && a.findingId().equals(findingId)).findFirst().orElse(null);
  }

  /** Findings minus the ones a person dismissed as wrong (UI-07): they count for nothing. */
  static List<Finding> notDismissed(List<Finding> findings, List<Annotation> marks) {
    return findings.stream().filter(f -> mark(marks, Annotation.Kind.DISMISSED, f.findingId()) == null).toList();
  }

  /** The quote is sent as it is, with {@code sensitive} set when it holds a sensitive value; the page masks it. */
  private static EvidenceView evidence(Evidence e, EnrollCheckPlugin p, SensitiveValues sv) {
    String sensitive = e.field() != null ? sensitive(e.field(), p) : null;
    if (sensitive == null) {
      sensitive = sv.in(e.quote()).orElse(null);
    }
    return new EvidenceView(e.documentId(), e.page(), e.quote(), e.field(),
        e.packetDocuments() == null || e.packetDocuments().isEmpty() ? null : e.packetDocuments(), sensitive);
  }

  /**
   * ISSUE when a shown finding names the requirement; otherwise from its rule outcomes: NOT_APPLICABLE when every
   * check says so (FR-05), COMPLETE only when every check passed, and NOT_CHECKED in every other case (a check
   * could not decide, was skipped, or the review didn't run the rules). A requirement is never shown complete
   * on a guess.
   */
  private static RequirementResult requirement(Requirement r, StoredPacket s, List<Finding> findings) {
    List<String> ids = findings.stream()
        .filter(f -> f.requirementId().equals(r.id()))
        .filter(f -> f.status() == FindingStatus.VERIFIED || f.status() == FindingStatus.UNVERIFIED)
        .map(Finding::findingId).toList();
    List<String> docs = s.documents().stream().filter(d -> d.typeId().equals(r.documentType()))
        .map(StoredPacket.StoredDocument::documentId).toList();
    List<String> outcomes = s.ruleOutcomes().getOrDefault(r.id(), List.of());
    String status;
    if (!ids.isEmpty()) {
      status = "ISSUE";
    } else if (outcomes.isEmpty()) {
      status = r.appliesWhen().test(s.applicant()) ? "NOT_CHECKED" : "NOT_APPLICABLE";
    } else if (outcomes.stream().allMatch("NOT_APPLICABLE"::equals)) {
      status = "NOT_APPLICABLE";
    } else if (outcomes.stream().allMatch("PASS"::equals) && s.status() != PacketStatus.FAILED
        && s.status() != PacketStatus.REVIEWING) {
      status = "COMPLETE";
    } else {
      status = "NOT_CHECKED";
    }
    return new RequirementResult(r.id(), r.description(), status, ids, docs);
  }

  /**
   * The recipient's name stays empty: the applicant form doesn't say which field names the recipient (the first
   * text field may name someone else). The email is the form's first email field.
   */
  private static ActionView action(Action a, StoredPacket s, String applicantName, String email, Instant created,
      int maxReminders) {
    return action(a, s, applicantName, email, created, 0, maxReminders, null);
  }

  /**
   * {@code actionId} is the web's id ({@link WebApprover#key}): action ids repeat across packets. While an action
   * waits, {@code reminders} and {@code escalatesAt} come from the approver (UI-09).
   */
  static ActionView action(Action a, StoredPacket s, String applicantName, String email, Instant created,
      int reminders, int maxReminders, Instant escalatesAt) {
    return action(a, s, applicantName, email, created, reminders, maxReminders, escalatesAt, null);
  }

  /**
   * {@code decided}: when and why the action was decided (UI-08), from the audit log; null while it waits. {@code
   * editedBy} names who edited the draft before approving it (FR-19), so the outbox can say so.
   */
  static ActionView action(Action a, StoredPacket s, String applicantName, String email, Instant created,
      int reminders, int maxReminders, Instant escalatesAt, PacketRepository.Decided decided) {
    return new ActionView(a.actionId(), s.packetId(), s.pluginId(), applicantName,
        a.actionType(), a.recipientRole(), "", email, "", a.draft(), a.findingIds(), a.status().name(), created,
        reminders, maxReminders, escalatesAt, a.decidedBy(), decided == null ? null : decided.at(),
        decided == null ? null : decided.reason(), a.outboxFile(), null,
        decided != null && decided.edited() ? a.decidedBy() : null, staffNote(a.status().name()),
        a.status() == org.enrollcheck.core.model.ActionStatus.ESCALATED
            ? ActionView.escalationNote(reminders > 0 ? reminders : maxReminders) : null, null);
  }

  /**
   * An action as its stored approval request shows it (hand-off mode, UI-08, UI-09): status, requested time, reminders
   * and escalation time come from the row, so they survive a restart. {@code decided}: the APPROVAL_DECIDED or
   * ESCALATED event of the audit log, for when, why and whether the draft was edited.
   */
  static ActionView action(org.enrollcheck.core.approval.PendingApproval row, StoredPacket s, String applicantName,
      String email, int maxReminders, org.enrollcheck.core.approval.ApprovalTiming timing,
      PacketRepository.Decided decided) {
    var a = row.action();
    var state = row.state();
    boolean waiting = state == org.enrollcheck.core.approval.PendingApproval.State.OPEN;
    String decidedBy = state == org.enrollcheck.core.approval.PendingApproval.State.ESCALATED
        ? org.enrollcheck.core.actors.ApprovalActor.ESCALATED_BY : a.decidedBy();
    Instant decidedAt = row.decidedAt() != null ? row.decidedAt() : decided == null ? null : decided.at();
    // A person's reason, or the escalation's; never a failure's technical cause (UI-12).
    String reason = decided != null ? decided.reason() : null;
    String status = state == org.enrollcheck.core.approval.PendingApproval.State.WITHDRAWN ? WITHDRAWN
        : a.status().name();
    return new ActionView(a.actionId(), s.packetId(), s.pluginId(), applicantName, a.actionType(), a.recipientRole(),
        "", email, "", a.draft(), a.findingIds(), status, row.createdAt(), row.reminders(), maxReminders,
        waiting ? row.escalatesAt(timing) : null, decidedBy, decidedAt, reason, row.outboxRef(), null,
        decided != null && decided.edited() ? a.decidedBy() : null, staffNote(status),
        state == org.enrollcheck.core.approval.PendingApproval.State.ESCALATED
            ? ActionView.escalationNote(row.reminders()) : null, null);
  }

  /**
   * The status of a WITHDRAWN request (FR-25, or every issue it asked about was dismissed). Its action keeps its last
   * status, so the view says so itself; the Approvals list and the packet leave it out (audit log only).
   */
  static final String WITHDRAWN = "WITHDRAWN";

  /** One issue a document request is based on, by its plain summary (demo polish P2). */
  public record FindingLabel(String findingId, String label) {}

  /** The staff-only note, while the draft can still be approved (waiting or escalated). */
  private static String staffNote(String status) {
    return status.equals("PENDING_APPROVAL") || status.equals("ESCALATED") ? ActionView.STAFF_NOTE : null;
  }

  /** The applicant form's first email field: where a document request would go. */
  static String email(StoredPacket s, EnrollCheckPlugin p) {
    return p.requirements().applicantFields().stream().filter(f -> f.type() == ApplicantField.Type.EMAIL)
        .findFirst().map(f -> s.applicant().getOrDefault(f.id(), "")).orElse("");
  }
}

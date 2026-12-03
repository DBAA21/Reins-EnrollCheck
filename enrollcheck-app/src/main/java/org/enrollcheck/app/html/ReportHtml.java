package org.enrollcheck.app.html;

import static org.enrollcheck.app.html.Html.esc;
import static org.enrollcheck.app.html.Icons.icon;

import com.fasterxml.jackson.core.JsonProcessingException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.enrollcheck.app.html.StatusMapping.SecondCheck;
import org.enrollcheck.app.html.StatusMapping.Tag;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.Citation;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.Evidence;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.Origin;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.model.SessionStatus;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.spi.EnrollCheckPlugin;
import org.enrollcheck.core.spi.Passage;
import org.enrollcheck.core.util.Json;

/**
 * The static report page for one review session (DECISIONS D6, DESIGN.md pattern j), rendered from
 * report.json and the trajectory. A pure function: no I/O besides bundled resources, no clock, and the
 * same inputs give the same bytes. Every string from the report, the trajectory or the plugin is escaped.
 */
public final class ReportHtml {

  /** The trajectory as read. {@code problem} is null when the file was found and every line parsed. */
  public record TrajectoryInput(List<TrajectoryEvent> events, String problem) {
    public TrajectoryInput {
      events = List.copyOf(events);
    }

    public static TrajectoryInput missing(String why) {
      return new TrajectoryInput(List.of(), why);
    }
  }

  private static final DateTimeFormatter TIME =
      DateTimeFormatter.ofPattern("MMM d, yyyy, h:mm:ss a z", Locale.US);
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US);

  private final ReviewReport report;
  private final TrajectoryInput trajectory;
  private final Optional<EnrollCheckPlugin> plugin;
  private final ZoneId zone;
  /** chunkId → template id, in order of first citation. */
  private final Map<String, String> passageTemplates = new LinkedHashMap<>();
  private final Map<String, List<String>> chunkRequirements = new LinkedHashMap<>();
  private final Map<String, Optional<Passage>> passages = new LinkedHashMap<>();
  private int evidenceCounter;

  private ReportHtml(ReviewReport report, TrajectoryInput trajectory, Optional<EnrollCheckPlugin> plugin, ZoneId zone) {
    this.report = report;
    this.trajectory = trajectory;
    this.plugin = plugin;
    this.zone = zone;
  }

  public static String render(ReviewReport report, TrajectoryInput trajectory, Optional<EnrollCheckPlugin> plugin,
      ZoneId zone) {
    return new ReportHtml(report, trajectory, plugin, zone).page();
  }

  // ---------------------------------------------------------------- page

  private String page() {
    List<Finding> shown = report.findings().stream().filter(StatusMapping::shown).toList();
    List<TrajectoryEvent> events = AuditRows.ordered(trajectory.events());
    String issues = issuesPanel(shown, events);
    String actions = actionsPanel(events);
    String audit = auditPanel(events);

    StringBuilder sb = new StringBuilder(64 * 1024);
    sb.append("<!doctype html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n")
        .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
        .append("<title>Packet ").append(esc(report.packetId())).append(" · EnrollCheck review</title>\n")
        .append("<style>\n").append(fontFaces()).append(resource("report/report.css")).append("</style>\n")
        .append("</head>\n<body>\n")
        .append("<a class=\"skip-link\" href=\"#main\">Skip to main content</a>\n")
        .append("<header class=\"app-header\"><span class=\"product\">EnrollCheck</span>")
        .append("<span class=\"plugin-badge\">").append(icon("puzzle")).append("<span>")
        .append(esc(report.pluginId())).append("</span></span></header>\n")
        .append("<main id=\"main\" tabindex=\"-1\">\n")
        .append(pageHeader(shown, events))
        .append("<div class=\"tabs\" role=\"tablist\" aria-label=\"Review sections\">")
        .append(tab("issues", "Issues (" + shown.size() + ")", true))
        .append(tab("actions", "Document requests (" + report.actions().size() + ")", false))
        .append(tab("audit", "Audit log (" + events.size() + ")", false))
        .append("</div>\n")
        .append(panel("issues", issues)).append(panel("actions", actions)).append(panel("audit", audit))
        .append("</main>\n")
        .append("<div class=\"scrim\" hidden></div>\n")
        .append("<aside id=\"side-panel\" class=\"side-panel\" role=\"complementary\" aria-labelledby=\"panel-title\" hidden>")
        .append("<div class=\"side-panel-header\"><h2 id=\"panel-title\" class=\"heading-md\" tabindex=\"-1\"></h2>")
        .append("<button type=\"button\" id=\"panel-close\" class=\"button-ghost icon-only\" aria-label=\"Close panel\" ")
        .append("title=\"Close panel\">").append(icon("x", 20)).append("</button></div>")
        .append("<div id=\"panel-body\" class=\"side-panel-body\"></div></aside>\n")
        .append(passageTemplatesHtml())
        .append("<script>\n").append(resource("report/report.js")).append("</script>\n")
        .append("</body>\n</html>\n");
    return sb.toString();
  }

  private String pageHeader(List<Finding> shown, List<TrajectoryEvent> events) {
    StringBuilder sb = new StringBuilder("<div class=\"page-header\">");
    sb.append("<h1 class=\"heading-lg\">Packet ").append(esc(report.packetId())).append("</h1>");
    sb.append("<div class=\"page-status\">").append(tag(StatusMapping.overall(shown, report.status())))
        .append("<span class=\"counts\">").append(esc(counts(shown, report.status()))).append("</span></div>");
    List<String> meta = new ArrayList<>();
    meta.add("Checked against: " + report.pluginId());
    asOfDate(events).ifPresent(d -> meta.add("As of " + d));
    if (report.startedAt() != null) {
      meta.add("Reviewed " + time(report.startedAt()));
    }
    sb.append("<p class=\"page-meta\">").append(esc(String.join(" · ", meta))).append("</p>");
    if (report.status() != SessionStatus.COMPLETED) {
      sb.append(stoppedNotice());
    }
    sb.append("<details class=\"tech\" data-sensitive><summary class=\"button-ghost\">Show technical details</summary>")
        .append("<dl class=\"tech-list\">");
    dt(sb, "Session", "<code>" + esc(report.sessionId()) + "</code>");
    dt(sb, "Status", "<code>" + esc(String.valueOf(report.status())) + "</code>");
    if (report.error() != null) {
      dt(sb, "Error", esc(report.error()));
    }
    dt(sb, "Model", "<code>" + esc(report.model()) + "</code>");
    if (report.usage() != null) {
      var u = report.usage();
      dt(sb, "Usage", esc(String.format(Locale.US, "%d model calls, %d tool steps, %,d in / %,d out tokens, $%.4f",
          u.llmCalls(), u.toolSteps(), u.inputTokens(), u.outputTokens(), u.costUsd())));
    }
    if (report.startedAt() != null && report.finishedAt() != null) {
      dt(sb, "Finished", esc(time(report.finishedAt())));
    }
    dt(sb, "Trajectory", "<code>" + esc(report.trajectoryPath()) + "</code>");
    sb.append("</dl></details></div>\n");
    return sb.toString();
  }

  private String stoppedNotice() {
    boolean budget = report.status() == SessionStatus.BUDGET_EXCEEDED;
    String title = budget ? "The review stopped at its spending limit." : "We couldn't finish reviewing this packet.";
    String body = "The issues below are what the review found before it stopped, so the list may be incomplete. "
        + "Run the review again to get a complete result.";
    return "<div class=\"inline-notification notification-danger\" role=\"alert\">" + icon("circle-alert", 20)
        + "<div><p class=\"notification-title\">" + esc(title) + "</p><p>" + esc(body) + "</p></div></div>";
  }

  /** Pattern a: who has to act. The applicant role word defaults to "Applicant" (DESIGN.md Known Gaps). */
  private static String counts(List<Finding> shown, SessionStatus status) {
    Map<String, Integer> byTone = StatusMapping.byTone(shown);
    if (byTone.isEmpty()) {
      return status == SessionStatus.COMPLETED ? "No issues found" : "No issues reported before it stopped";
    }
    List<String> parts = new ArrayList<>();
    if (byTone.containsKey("danger")) {
      int n = byTone.get("danger");
      parts.add("Applicant needs to provide " + n + (n == 1 ? " document" : " documents"));
    }
    if (byTone.containsKey("attention")) {
      int n = byTone.get("attention");
      parts.add("Staff need to decide on " + n + (n == 1 ? " issue" : " issues"));
    }
    return String.join(" · ", parts);
  }

  private static String tab(String id, String label, boolean selected) {
    return "<button type=\"button\" role=\"tab\" class=\"tab\" id=\"tab-" + id + "\" aria-controls=\"panel-" + id
        + "\" aria-selected=\"" + selected + "\"" + (selected ? "" : " tabindex=\"-1\"") + ">" + esc(label) + "</button>";
  }

  private static String panel(String id, String content) {
    return "<section class=\"tab-panel\" id=\"panel-" + id + "\" role=\"tabpanel\" aria-labelledby=\"tab-" + id
        + "\" tabindex=\"0\">\n" + content + "</section>\n";
  }

  // ---------------------------------------------------------------- issues

  private record Doc(String id, String declaredType, String label) {}

  /** A group of findings under one document heading. {@code docId} is null for "not in packet". */
  private record Group(String key, String docId, String label, List<Finding> findings) {}

  private String issuesPanel(List<Finding> shown, List<TrajectoryEvent> events) {
    Map<String, Doc> docs = documents(events);
    Map<String, Group> groups = new LinkedHashMap<>();
    for (Doc d : docs.values()) {
      groups.put(d.id(), new Group("doc-" + groups.size(), d.id(), d.label(), new ArrayList<>()));
    }
    for (Finding f : shown) {
      String docId = f.evidence().stream().filter(e -> !e.isAbsence()).map(Evidence::documentId).findFirst().orElse(null);
      if (docId != null) {
        groups.computeIfAbsent(docId, id -> new Group("doc-" + groups.size(), id, docLabel(docs, id), new ArrayList<>()))
            .findings().add(f);
      } else {
        String typeLabel = requiredTypeLabel(f.requirementId());
        groups.computeIfAbsent("missing:" + typeLabel,
            k -> new Group("missing-" + groups.size(), null, typeLabel, new ArrayList<>())).findings().add(f);
      }
    }

    StringBuilder sb = new StringBuilder("<div class=\"review-layout\">");
    sb.append("<nav class=\"doc-list\" aria-label=\"Documents\"><h2 class=\"heading-sm\">Documents</h2><ul>");
    for (Group g : groups.values()) {
      Tag t = g.findings().stream().map(StatusMapping::finding)
          .max((a, b) -> Integer.compare(a.severity(), b.severity())).orElse(
              report.status() == SessionStatus.COMPLETED ? StatusMapping.COMPLETE : StatusMapping.NOT_CHECKED);
      sb.append("<li><a href=\"#").append(esc(g.key())).append("\">").append(esc(g.label())).append("</a>")
          .append("<span class=\"doc-meta\">")
          .append(g.docId() == null ? "Not in packet" : "<code>" + esc(g.docId()) + "</code>")
          .append("</span>").append(tag(t)).append("</li>");
    }
    if (groups.isEmpty()) {
      sb.append("<li class=\"muted\">No document list in the trajectory</li>");
    }
    sb.append("</ul></nav><div class=\"findings\">");
    if (shown.isEmpty()) {
      sb.append(report.status() == SessionStatus.COMPLETED
          ? emptyState("circle-check", "No issues found", "Every requirement that applies to this packet is met.")
          : emptyState("circle-alert", "No issues before the review stopped",
              "The review stopped before it reported any issues. Run it again to get a result."));
    }
    for (Group g : groups.values()) {
      if (g.findings().isEmpty()) {
        continue;
      }
      sb.append("<section class=\"finding-group\" id=\"").append(esc(g.key())).append("\" aria-labelledby=\"")
          .append(esc(g.key())).append("-h\"><h2 class=\"heading-sm\" id=\"").append(esc(g.key())).append("-h\">")
          .append(esc(g.label()));
      if (g.docId() != null) {
        sb.append(" <code>").append(esc(g.docId())).append("</code>");
      }
      sb.append("</h2><ul class=\"finding-list\">");
      for (Finding f : g.findings()) {
        sb.append(findingRow(f, g, docs));
      }
      sb.append("</ul></section>");
    }
    sb.append("</div></div>\n");
    return sb.toString();
  }

  private String findingRow(Finding f, Group g, Map<String, Doc> docs) {
    boolean supported = supported(f);
    StringBuilder sb = new StringBuilder("<li class=\"finding-row").append(supported ? "" : " unsupported").append("\">");
    sb.append("<div class=\"finding-head\">").append(tag(StatusMapping.finding(f)));
    if (!supported) {
      sb.append(tag(StatusMapping.NO_VALID_CITATION));
    }
    sb.append("<span class=\"what\">").append(esc(f.description())).append("</span></div>");
    sb.append("<p class=\"finding-doc\">").append(g.docId() == null ? "Not in packet" : esc(g.label())).append("</p>");

    sb.append("<div class=\"finding-citation\">");
    if (!supported) {
      sb.append("<span>No rule was found for this issue. Check it yourself before acting on it.</span>");
    }
    for (Citation c : f.citations()) {
      sb.append("<span class=\"citation\">");
      Optional<Passage> resolved = passage(c.chunkId());
      if (resolved.isPresent()) {
        chunkRequirements.computeIfAbsent(c.chunkId(), k -> new ArrayList<>());
        if (!chunkRequirements.get(c.chunkId()).contains(f.requirementId())) {
          chunkRequirements.get(c.chunkId()).add(f.requirementId());
        }
        String tpl = passageTemplates.computeIfAbsent(c.chunkId(), k -> "passage-" + passageTemplates.size());
        // The plugin's section label, never the one in the finding (pattern b.3: sources come from the plugin).
        String section = resolved.get().section();
        sb.append("<button type=\"button\" class=\"link\" data-passage=\"").append(tpl).append("\" data-title=\"")
            .append(esc(section)).append("\">").append(esc(section)).append("</button>");
      } else {
        sb.append("<span>").append(esc(c.section())).append("</span>");
      }
      sb.append(" · <code>").append(esc(c.ruleId())).append("</code> · <span class=\"source\">")
          .append(esc(source(c.chunkId()))).append("</span></span>");
    }
    sb.append("</div>");

    sb.append(evidence(f, docs));

    SecondCheck sc = StatusMapping.secondCheck(f.status());
    if (sc != null) {
      sb.append("<p class=\"second-check fg-").append(sc.role()).append("\">").append(icon(sc.icon()))
          .append("<span>").append(esc(sc.label())).append("</span></p>");
      if (f.status() == org.enrollcheck.core.model.FindingStatus.UNVERIFIED && f.verdictReason() != null) {
        sb.append("<p class=\"verdict-reason\">The second check said: ").append(esc(f.verdictReason())).append("</p>");
      }
    }
    sb.append("<p class=\"finding-meta\">Issue <code>").append(esc(f.findingId())).append("</code> · Requirement ")
        .append(esc(f.requirementId())).append(" · ")
        .append(f.origin() == Origin.RULE ? "Found by a requirement check" : "Found by the automated review")
        .append("</p></li>");
    return sb.toString();
  }

  /** Quotes are hidden by default (pattern j); a blank field and "not in packet" carry no document text. */
  private String evidence(Finding f, Map<String, Doc> docs) {
    List<String> open = new ArrayList<>();
    List<String> hidden = new ArrayList<>();
    for (Evidence e : f.evidence()) {
      if (e.isAbsence()) {
        open.add("Not in packet. Documents in the packet: "
            + (e.packetDocuments() == null || e.packetDocuments().isEmpty() ? "none"
                : String.join(", ", e.packetDocuments())));
      } else if (e.isBlankField()) {
        open.add(where(e, docs) + ", field “" + e.field() + "” is blank");
      } else {
        hidden.add(where(e, docs) + ": “" + e.quote() + "”");
      }
    }
    StringBuilder sb = new StringBuilder("<div class=\"evidence\">");
    for (String s : open) {
      sb.append("<p>").append(esc(s)).append("</p>");
    }
    if (!hidden.isEmpty()) {
      String id = "evidence-" + (++evidenceCounter);
      sb.append("<div class=\"reveal-row\"><button type=\"button\" class=\"button-ghost reveal\" aria-expanded=\"false\" ")
          .append("aria-controls=\"").append(id).append("\"><span class=\"icon-show\">").append(icon("eye", 20))
          .append("</span><span class=\"icon-hide\" hidden>").append(icon("eye-off", 20))
          .append("</span><span class=\"reveal-label\">Show evidence</span></button>")
          .append("<span class=\"masked\">Evidence hidden</span></div><ul class=\"evidence-items\" id=\"").append(id)
          .append("\" hidden>");
      for (String s : hidden) {
        sb.append("<li>").append(esc(s)).append("</li>");
      }
      sb.append("</ul>");
    }
    return sb.append("</div>").toString();
  }

  private static String where(Evidence e, Map<String, Doc> docs) {
    String doc = docs.containsKey(e.documentId()) ? docs.get(e.documentId()).label() + " (" + e.documentId() + ")"
        : e.documentId();
    return (e.page() == null ? "" : "Page " + e.page() + " of ") + doc;
  }

  /**
   * Pattern b: a finding is unsupported when it has no citation, or (with the plugin at hand) none of its
   * citations names a passage in the plugin's corpus. The quote check stays with the Judge and the eval.
   */
  private boolean supported(Finding f) {
    if (f.citations().isEmpty()) {
      return false;
    }
    if (plugin.isEmpty()) {
      return true;
    }
    return f.citations().stream().anyMatch(c -> passage(c.chunkId()).isPresent());
  }

  private Optional<Passage> passage(String chunkId) {
    return passages.computeIfAbsent(chunkId, id -> plugin.flatMap(p -> p.corpus().passage(id)));
  }

  private static String source(String chunkId) {
    int hash = chunkId.indexOf('#');
    return "Source: " + (hash > 0 ? chunkId.substring(0, hash) : chunkId);
  }

  private Map<String, Doc> documents(List<TrajectoryEvent> events) {
    Map<String, Doc> docs = new LinkedHashMap<>();
    events.stream().filter(e -> e.eventType() == EventType.PACKET_LOADED).findFirst().ifPresent(e -> {
      if (e.payload() != null && e.payload().get("documents") instanceof List<?> list) {
        for (Object o : list) {
          if (o instanceof Map<?, ?> m && m.get("documentId") != null) {
            String id = String.valueOf(m.get("documentId"));
            String type = m.get("declaredType") == null ? "" : String.valueOf(m.get("declaredType"));
            docs.put(id, new Doc(id, type, typeLabel(type)));
          }
        }
      }
    });
    return docs;
  }

  private String typeLabel(String typeId) {
    return plugin.flatMap(p -> p.requirements().documentType(typeId)).map(t -> t.label())
        .orElse(typeId.isEmpty() ? "Document" : Html.humanize(typeId));
  }

  private String docLabel(Map<String, Doc> docs, String id) {
    return docs.containsKey(id) ? docs.get(id).label() : "Document " + id;
  }

  private String requiredTypeLabel(String requirementId) {
    return plugin.flatMap(p -> p.requirements().requirement(requirementId)).map(r -> typeLabel(r.documentType()))
        .orElse("Required document for " + requirementId);
  }

  private String passageTemplatesHtml() {
    StringBuilder sb = new StringBuilder();
    passageTemplates.forEach((chunkId, tplId) -> {
      Passage p = passage(chunkId).orElseThrow();
      sb.append("<template id=\"").append(tplId).append("\"><p class=\"panel-meta\"><code>").append(esc(chunkId))
          .append("</code> · <span class=\"source\">").append(esc(source(chunkId))).append("</span></p>")
          .append("<div class=\"excerpt\">");
      for (String para : p.text().split("\\n\\s*\\n")) {
        if (!para.isBlank()) {
          sb.append("<p>").append(esc(para.strip())).append("</p>");
        }
      }
      sb.append("</div><div class=\"why-applies\"><p class=\"why-title\">Why this applies</p><ul>");
      for (String reqId : chunkRequirements.getOrDefault(chunkId, List.of())) {
        String desc = plugin.flatMap(pl -> pl.requirements().requirement(reqId)).map(r -> r.description()).orElse("");
        sb.append("<li>Cited for requirement ").append(esc(reqId)).append(desc.isEmpty() ? "" : ": " + esc(desc))
            .append("</li>");
      }
      sb.append("</ul></div></template>\n");
    });
    return sb.toString();
  }

  // ---------------------------------------------------------------- actions

  private String actionsPanel(List<TrajectoryEvent> events) {
    if (report.actions().isEmpty()) {
      return emptyState("inbox", "No document requests",
          "No document request was proposed for this packet. They are built only from double-checked issues.");
    }
    StringBuilder sb = new StringBuilder("<div class=\"table-wrap\"><table class=\"data-table\"><thead><tr>")
        .append("<th scope=\"col\">Status</th><th scope=\"col\">Type</th><th scope=\"col\">Recipient</th>")
        .append("<th scope=\"col\">Issues</th><th scope=\"col\">Decided by</th><th scope=\"col\">Outbox file</th>")
        .append("</tr></thead><tbody>");
    for (int i = 0; i < report.actions().size(); i++) {
      Action a = report.actions().get(i);
      sb.append("<tr><td>").append(tag(StatusMapping.action(a.status()))).append("</td><td><a href=\"#draft-")
          .append(i).append("\">").append(esc(Html.humanize(a.actionType()))).append("</a></td><td>")
          .append(esc(Html.humanize(a.recipientRole()))).append("</td><td>");
      sb.append(String.join(", ", a.findingIds().stream().map(id -> "<code>" + esc(id) + "</code>").toList()));
      sb.append("</td><td>").append(esc(decider(a.decidedBy())));
      decidedAt(events, a.actionId()).ifPresent(t -> sb.append("<br><span class=\"decided-at\">").append(esc(time(t)))
          .append("</span>"));
      sb.append("</td><td>")
          .append(a.outboxFile() == null ? "Not saved" : "<code>" + esc(a.outboxFile()) + "</code>")
          .append("</td></tr>");
    }
    sb.append("</tbody></table></div>");
    for (int i = 0; i < report.actions().size(); i++) {
      Action a = report.actions().get(i);
      sb.append("<section class=\"draft\" id=\"draft-").append(i).append("\" aria-labelledby=\"draft-")
          .append(i).append("-h\"><h2 class=\"heading-sm\" id=\"draft-").append(i)
          .append("-h\">").append(esc(Html.humanize(a.actionType()))).append(" to ")
          .append(esc(a.recipientRole())).append(" <code>").append(esc(a.actionId())).append("</code></h2>")
          .append("<p class=\"caption muted\">").append(esc(nextStep(a))).append("</p>")
          .append("<div class=\"email-preview\">").append(esc(a.draft())).append("</div></section>");
    }
    return sb.append('\n').toString();
  }

  /** Pattern d: when the action was decided, from its APPROVAL_DECIDED or ESCALATED event. */
  private static Optional<Instant> decidedAt(List<TrajectoryEvent> events, String actionId) {
    Instant at = null;
    for (TrajectoryEvent e : events) {
      if ((e.eventType() == EventType.APPROVAL_DECIDED || e.eventType() == EventType.ESCALATED) && e.payload() != null
          && actionId.equals(String.valueOf(e.payload().get("actionId")))) {
        at = e.timestamp();
      }
    }
    return Optional.ofNullable(at);
  }

  private static String decider(String by) {
    if (by == null) {
      return "Nobody yet";
    }
    if (by.startsWith("policy:") || by.startsWith("timer:")) {
      return "Automated policy";
    }
    return by;
  }

  private static String nextStep(Action a) {
    return switch (a.status()) {
      case PROPOSED -> "Proposed, but the review stopped before anyone was asked to approve it.";
      case PENDING_APPROVAL -> "Waiting for a person to approve it. Nothing was saved to the outbox.";
      case APPROVED -> "Approved, but not saved to the outbox.";
      case EXECUTED -> "Saved to the outbox exactly as shown.";
      case REJECTED -> "Rejected. Nothing was saved to the outbox.";
      case ESCALATED -> "No decision after the approval reminders, so an admin needs to decide. Nothing was saved to the outbox.";
    };
  }

  // ---------------------------------------------------------------- audit log

  private String auditPanel(List<TrajectoryEvent> events) {
    StringBuilder sb = new StringBuilder();
    if (trajectory.problem() != null) {
      sb.append("<div class=\"inline-notification notification-caution\" role=\"status\">").append(icon("circle-alert", 20))
          .append("<div><p class=\"notification-title\">")
          .append(esc(events.isEmpty() ? "The audit log isn't available." : "Part of the audit log couldn't be read."))
          .append("</p><p>").append(esc(trajectory.problem())).append("</p></div></div>");
    }
    if (events.isEmpty()) {
      if (trajectory.problem() == null) {
        sb.append(emptyState("file-text", "No events", "This session logged no steps."));
      }
      return sb.toString();
    }
    sb.append("<div class=\"toolbar\"><button type=\"button\" id=\"audit-sort\" class=\"button-ghost\" aria-pressed=\"false\">")
        .append(icon("arrow-down-up", 20)).append("<span>Show newest first</span></button></div>");
    sb.append("<ol class=\"audit-list\" id=\"audit-list\">");
    for (TrajectoryEvent e : events) {
      AuditRows.Row row = AuditRows.row(e);
      sb.append("<li class=\"audit-event\"><div class=\"audit-row\"><time class=\"audit-time\" datetime=\"")
          .append(esc(String.valueOf(e.timestamp()))).append("\">").append(esc(time(e.timestamp()))).append("</time>")
          .append("<span class=\"audit-label\">").append(icon(row.icon())).append("<span>").append(esc(row.label()))
          .append("</span></span><span class=\"audit-summary\">").append(esc(row.summary())).append("</span>")
          .append("<span class=\"audit-actor\">").append(esc(row.actor())).append("</span></div>");
      sb.append("<details class=\"tech\" data-sensitive><summary class=\"button-ghost\">Show technical details</summary>")
          .append("<dl class=\"tech-list\">");
      dt(sb, "Component", "<code>" + esc(e.actor()) + "</code>");
      dt(sb, "Event", "<code>" + esc(String.valueOf(e.eventType())) + "</code>");
      dt(sb, "Sequence", "<code>" + e.seq() + "</code>");
      if (e.latencyMs() != null) {
        dt(sb, "Duration", esc(String.format(Locale.US, "%,d ms", e.latencyMs())));
      }
      if (e.inputTokens() != null || e.outputTokens() != null) {
        dt(sb, "Tokens", esc(String.format(Locale.US, "%,d in / %,d out",
            e.inputTokens() == null ? 0 : e.inputTokens(), e.outputTokens() == null ? 0 : e.outputTokens())));
      }
      sb.append("</dl><div class=\"code-block\"><button type=\"button\" class=\"button-ghost copy\">")
          .append(icon("copy", 20)).append("<span>Copy</span></button><pre><code>").append(esc(json(e.payload())))
          .append("</code></pre></div></details></li>");
    }
    return sb.append("</ol>\n").toString();
  }

  private static String json(Object payload) {
    try {
      return Json.mapper().writerWithDefaultPrettyPrinter().writeValueAsString(payload == null ? Map.of() : payload);
    } catch (JsonProcessingException ex) {
      return String.valueOf(payload);
    }
  }

  // ---------------------------------------------------------------- shared pieces

  static String tag(Tag t) {
    return "<span class=\"status-tag tag-" + t.role() + "\">" + icon(t.icon()) + "<span>" + esc(t.label())
        + "</span></span>";
  }

  private static String emptyState(String iconName, String title, String text) {
    return "<div class=\"empty-state\">" + icon(iconName, 40) + "<h2 class=\"heading-md\">" + esc(title) + "</h2><p>"
        + esc(text) + "</p></div>";
  }

  private static void dt(StringBuilder sb, String term, String html) {
    sb.append("<dt>").append(esc(term)).append("</dt><dd>").append(html).append("</dd>");
  }

  private String time(Instant t) {
    return t == null ? "" : TIME.format(t.atZone(zone));
  }

  /** "2026-09-01" → "Sep 1, 2026"; anything else as given. */
  static String date(String iso) {
    try {
      return DATE.format(LocalDate.parse(iso));
    } catch (DateTimeParseException ex) {
      return iso;
    }
  }

  private static Optional<String> asOfDate(List<TrajectoryEvent> events) {
    return events.stream().filter(e -> e.eventType() == EventType.SESSION_STARTED && e.payload() != null)
        .map(e -> e.payload().get("asOfDate")).filter(v -> v != null).map(v -> date(String.valueOf(v))).findFirst();
  }

  private static String fontFaces() {
    return face("Inter", 400, "Inter-400-Latin.woff2")
        + face("Inter", 500, "Inter-500-Latin.woff2")
        + face("Inter", 600, "Inter-600-Latin.woff2")
        + face("JetBrains Mono", 400, "JetBrainsMono-400-Latin.woff2");
  }

  private static String face(String family, int weight, String file) {
    String b64 = Base64.getEncoder().encodeToString(bytes("report/fonts/" + file));
    return "@font-face{font-family:\"" + family + "\";font-style:normal;font-weight:" + weight
        + ";font-display:swap;src:url(data:font/woff2;base64," + b64 + ") format(\"woff2\");}\n";
  }

  private static String resource(String path) {
    return new String(bytes(path), StandardCharsets.UTF_8);
  }

  private static byte[] bytes(String path) {
    try (InputStream in = ReportHtml.class.getClassLoader().getResourceAsStream(path)) {
      if (in == null) {
        throw new IllegalStateException("missing resource " + path);
      }
      return in.readAllBytes();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}

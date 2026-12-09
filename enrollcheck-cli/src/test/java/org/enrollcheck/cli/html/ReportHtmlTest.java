package org.enrollcheck.cli.html;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.cli.html.ReportFixtures.START;
import static org.enrollcheck.cli.html.ReportFixtures.citation;
import static org.enrollcheck.cli.html.ReportFixtures.ev;
import static org.enrollcheck.cli.html.ReportFixtures.finding;
import static org.enrollcheck.cli.html.ReportFixtures.fullReport;
import static org.enrollcheck.cli.html.ReportFixtures.fullTrajectory;

import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.enrollcheck.core.model.Citation;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.api.model.Evidence;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.api.model.FindingType;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.model.SessionStatus;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.model.Usage;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.junit.jupiter.api.Test;

/** The report page (D6, DESIGN.md pattern j) from a hand-built report and trajectory. */
class ReportHtmlTest {

  private static final ZoneId UTC = ZoneId.of("UTC");
  private static final Optional<EnrollCheckPlugin> DAYCARE = PluginRegistry.fromClasspath().find("daycare-ma");

  private static String render(ReviewReport r, List<TrajectoryEvent> events) {
    return ReportHtml.render(r, new ReportHtml.TrajectoryInput(events, null), DAYCARE, UTC);
  }

  private static int count(String html, String needle) {
    Matcher m = Pattern.compile(Pattern.quote(needle)).matcher(html);
    int n = 0;
    while (m.find()) {
      n++;
    }
    return n;
  }

  private static String findingRow(String html, String findingId) {
    int at = html.indexOf("<code>" + findingId + "</code>");
    assertThat(at).as("finding " + findingId).isPositive();
    int start = html.lastIndexOf("<li class=\"finding-row", at);
    return html.substring(start, html.indexOf("</li>", at) + 5);
  }

  private static ReviewReport withFindings(ReviewReport r, List<Finding> findings) {
    return new ReviewReport(r.sessionId(), r.packetId(), r.pluginId(), r.status(), r.error(), r.model(),
        r.startedAt(), r.finishedAt(), findings, List.of(), r.counts(), r.usage(), r.trajectoryPath());
  }

  @Test
  void rendersFindingsActionsAndEveryTrajectoryEvent() {
    String html = render(fullReport(), fullTrajectory());

    for (String id : List.of("f-missing", "f-expired", "f-unsigned", "f-late", "f-inconsistent")) {
      assertThat(html).contains("<code>" + id + "</code>");
    }
    assertThat(html).contains("Issues (5)").contains("Document requests (3)").contains("Audit log (10)");
    // One audit row per event, in seq order.
    assertThat(count(html, "<li class=\"audit-event\">")).isEqualTo(10);
    int last = -1;
    for (int seq = 1; seq <= 10; seq++) {
      int at = html.indexOf("<dt>Sequence</dt><dd><code>" + seq + "</code>");
      assertThat(at).as("seq " + seq).isGreaterThan(last);
      last = at;
    }
    // Actions: pattern i labels, drafts exactly as written, who decided.
    assertThat(html).contains(">Saved to outbox<").contains(">Escalated<").contains(">Rejected<")
        .contains("Dear parent,\nplease send the exam form.").contains("<code>out/outbox/s-a1.txt</code>")
        .contains(">jordan<").contains("Automated policy");
    // Documents come from PACKET_LOADED with the plugin's labels; the missing one is "Not in packet".
    assertThat(html).contains(">Immunization record<").contains(">Child face sheet with emergency contacts<")
        .contains("Not in packet").contains(">Physical examination statement<");
    // Header: overall status is the most severe, who has to act (pattern a), as-of date.
    assertThat(html).contains("<div class=\"page-status\"><span class=\"status-tag tag-danger\">")
        .contains("Applicant needs to provide 2 documents · Staff need to decide on 3 issues")
        .contains("As of Sep 1, 2026");
  }

  @Test
  void unverifiedShowsNeedsReviewWithTheJudgesReason() {
    String row = findingRow(render(fullReport(), fullTrajectory()), "f-expired");
    assertThat(row).contains("tag-attention").contains(">Needs review<").doesNotContain(">Expired<")
        .contains("Second check still disagrees").contains("The second check said: The cited passage sets no expiry.");

    assertThat(findingRow(render(fullReport(), fullTrajectory()), "f-missing")).contains("Double-checked")
        .doesNotContain("The second check said");
    assertThat(findingRow(render(fullReport(), fullTrajectory()), "f-unsigned")).contains("Not double-checked yet")
        .contains("field “parentSignature” is blank");
  }

  @Test
  void withdrawnFindingsAppearOnlyInTheAuditTrail() {
    String html = render(fullReport(), fullTrajectory());
    assertThat(html).doesNotContain("<code>f-withdrawn</code>").doesNotContain("Withdrawn quote");
    assertThat(html).contains("Issue f-withdrawn was withdrawn");
  }

  @Test
  void evidenceQuotesAreHiddenByDefault() {
    String row = findingRow(render(fullReport(), fullTrajectory()), "f-expired");
    assertThat(row).contains("aria-expanded=\"false\"").contains("Show evidence").contains("Evidence hidden");
    // The quote is in the page, inside a list that starts hidden.
    Matcher m = Pattern.compile("<ul class=\"evidence-items\" id=\"[^\"]+\" hidden><li>([^<]*)</li>").matcher(row);
    assertThat(m.find()).isTrue();
    assertThat(m.group(1)).contains("Date: 2024-12-26");
    // Raw payloads (which carry page text) sit in collapsed technical details.
    String html = render(fullReport(), fullTrajectory());
    // One per audit event (10), plus the page header's (it can hold the error text).
    assertThat(count(html, "<details class=\"tech\" data-sensitive>")).isEqualTo(10 + 1);
    assertThat(html).doesNotContain("<details class=\"tech\" data-sensitive open");
  }

  @Test
  void escapesUntrustedTextEverywhere() {
    String evil = "<script>alert(1)</script><img src=x onerror=alert(2)>\"'";
    Finding f = new Finding("f<1>", "DC-01", "DC-01:rule", FindingType.EXPIRED,
        org.enrollcheck.core.model.Origin.LLM, evil, List.of(Evidence.quote("d2", 1, evil)),
        List.of(new Citation("r" + evil, "no-such" + evil, "Section " + evil)), FindingStatus.UNVERIFIED, evil);
    ReviewReport r = new ReviewReport("s-1", "pk" + evil, "daycare-ma", SessionStatus.FAILED, evil, "m" + evil,
        START, START, List.of(f), List.of(new org.enrollcheck.core.model.Action("a1", "x" + evil, "r" + evil,
            evil, List.of("f<1>"), org.enrollcheck.core.model.ActionStatus.REJECTED, evil)),
        Map.of(), Usage.NONE, "t" + evil);
    List<TrajectoryEvent> events = List.of(ev(1, "a" + evil, EventType.ERROR, Map.of("step", evil, "cause", evil)),
        ev(2, "s", EventType.APPROVAL_DECIDED, Map.of("actionId", "a1", "outcome", "REJECTED", "decidedBy", evil,
            "reason", evil)));

    String html = render(r, events);

    assertThat(count(html, "<script")).as("only the page's own script").isEqualTo(1);
    assertThat(count(html, "</script>")).isEqualTo(1);
    // No markup from the input survives; as escaped text it is harmless.
    assertThat(html).doesNotContain("<img").doesNotContain("onerror=alert(2)>");
    assertThat(html).contains("&lt;script&gt;alert(1)&lt;/script&gt;&lt;img src=x onerror=alert(2)&gt;&quot;&#39;");
  }

  @Test
  void hasSkipLinkLandmarksAndOneH1() {
    String html = render(fullReport(), fullTrajectory());
    String body = html.substring(html.indexOf("<body>"));
    assertThat(html).startsWith("<!doctype html>").contains("<html lang=\"en\">");
    // The skip link is the first focusable element.
    assertThat(body.indexOf("<a class=\"skip-link\" href=\"#main\">Skip to main content</a>"))
        .isLessThan(body.indexOf("<button")).isLessThan(body.indexOf("<a href"));
    assertThat(html).contains("<header class=\"app-header\">").contains("<main id=\"main\"")
        .contains("role=\"complementary\"").contains("<nav class=\"doc-list\" aria-label=\"Documents\">");
    assertThat(count(html, "<h1")).isEqualTo(1);
    assertThat(count(html, "role=\"tab\" class=\"tab\"")).isEqualTo(3);
    assertThat(count(html, "role=\"tabpanel\"")).isEqualTo(3);
    assertThat(html).contains("aria-controls=\"panel-issues\" aria-selected=\"true\"")
        .contains("aria-label=\"Close panel\"");
    // Icons are decorative: the label next to them says the same thing.
    assertThat(count(html, "<svg")).isEqualTo(count(html, "<svg aria-hidden=\"true\""));
  }

  @Test
  void citationOpensThePassageFromThePluginCorpus() {
    String html = render(fullReport(), fullTrajectory());
    String passage = DAYCARE.orElseThrow().corpus().passage(ReportFixtures.CHUNK).orElseThrow().text();
    String firstWords = passage.strip().split("\\n")[0];
    firstWords = firstWords.substring(0, Math.min(40, firstWords.length()));

    assertThat(html).contains("data-passage=\"passage-0\" data-title=\"606 CMR 7.04(7) Children’s Records\"");
    int tpl = html.indexOf("<template id=\"passage-0\">");
    assertThat(tpl).isPositive();
    String template = html.substring(tpl, html.indexOf("</template>", tpl));
    assertThat(template).contains(Html.esc(firstWords)).contains("Why this applies")
        .contains("Cited for requirement DC-01").contains("Cited for requirement DC-02");
    // One template per cited passage, however many findings cite it.
    assertThat(count(html, "<template id=")).isEqualTo(1);
  }

  @Test
  void unresolvedCitationIsMarkedUnsupported() {
    Finding noSuchChunk = finding("f-bad", "DC-01", FindingType.EXPIRED, FindingStatus.VERIFIED, "ok",
        List.of(Evidence.quote("d2", 1, "q")), List.of(new Citation("DC-01:x", "eec#nowhere", "Made-up section")));
    Finding noCitation = finding("f-none", "DC-01", FindingType.EXPIRED, FindingStatus.VERIFIED, "ok",
        List.of(Evidence.quote("d2", 1, "q")), List.of());
    Finding good = finding("f-good", "DC-01", FindingType.EXPIRED, FindingStatus.VERIFIED, "ok",
        List.of(Evidence.quote("d2", 1, "q")), List.of(citation("DC-01:expiry")));
    String html = render(withFindings(fullReport(), List.of(noSuchChunk, noCitation, good)), fullTrajectory());

    for (String id : List.of("f-bad", "f-none")) {
      assertThat(findingRow(html, id)).startsWith("<li class=\"finding-row unsupported\">")
          .contains("No valid citation")
          .contains("No rule was found for this issue. Check it yourself before acting on it.");
    }
    assertThat(findingRow(html, "f-bad")).doesNotContain("data-passage").contains("Made-up section");
    assertThat(findingRow(html, "f-good")).startsWith("<li class=\"finding-row\">").doesNotContain("No valid citation");
  }

  @Test
  void aFailedReportShowsTheErrorAndPartialResults() {
    ReviewReport ok = fullReport();
    ReviewReport failed = new ReviewReport(ok.sessionId(), ok.packetId(), ok.pluginId(), SessionStatus.FAILED,
        "judge (round 0) timed out", ok.model(), ok.startedAt(), ok.finishedAt(), ok.findings(), List.of(),
        ok.counts(), ok.usage(), ok.trajectoryPath());
    String html = render(failed, fullTrajectory());
    assertThat(html).contains("role=\"alert\"").contains("We couldn&#39;t finish reviewing this packet.")
        .contains("<dd>judge (round 0) timed out</dd>").contains("<code>f-missing</code>");

    ReviewReport budget = new ReviewReport(ok.sessionId(), ok.packetId(), ok.pluginId(),
        SessionStatus.BUDGET_EXCEEDED, "cap", ok.model(), ok.startedAt(), ok.finishedAt(), List.of(), List.of(),
        ok.counts(), ok.usage(), ok.trajectoryPath());
    assertThat(render(budget, fullTrajectory())).contains("The review stopped at its spending limit.")
        .contains("No issues before the review stopped").contains(">No issues reported before it stopped<")
        .doesNotContain(">No issues found<");
  }

  @Test
  void aCompletedReportWithoutFindingsSaysSo() {
    String html = render(withFindings(fullReport(), List.of()), fullTrajectory());
    assertThat(html).contains("<span class=\"status-tag tag-success\">").contains(">Complete<")
        .contains("No issues found").contains("No document requests").doesNotContain("role=\"alert\"");
  }

  @Test
  void timestampsAreAbsoluteWithSecondsAndZone() {
    String html = render(fullReport(), fullTrajectory());
    assertThat(html).contains("Reviewed Dec 3, 2026, 12:46:51 AM UTC")
        .contains("<time class=\"audit-time\" datetime=\"2026-12-03T00:46:52.496Z\">Dec 3, 2026, 12:46:52 AM UTC</time>");
    String ny = ReportHtml.render(fullReport(), new ReportHtml.TrajectoryInput(fullTrajectory(), null), DAYCARE,
        ZoneId.of("America/New_York"));
    assertThat(ny).contains("Reviewed Dec 2, 2026, 7:46:51 PM EST");
  }

  @Test
  void sameInputsGiveIdenticalOutput() {
    assertThat(render(fullReport(), fullTrajectory())).isEqualTo(render(fullReport(), fullTrajectory()));
  }

  @Test
  void aMissingTrajectoryStillRendersWithANotice() {
    String html = ReportHtml.render(fullReport(), ReportHtml.TrajectoryInput.missing("Not found at x.jsonl."),
        DAYCARE, UTC);
    assertThat(html).contains("Audit log (0)").contains("The audit log isn&#39;t available.")
        .contains("Not found at x.jsonl.").contains("<code>f-missing</code>");
  }

  @Test
  void withoutThePluginItFallsBackToIds() {
    String html = ReportHtml.render(fullReport(), new ReportHtml.TrajectoryInput(fullTrajectory(), null),
        Optional.empty(), UTC);
    assertThat(html).contains(">daycare-ma<").doesNotContain("<template id=").doesNotContain("No valid citation")
        .contains(">Immunization record<");
  }

  @Test
  void aStoppedReviewIsNeverComplete() {
    ReviewReport ok = fullReport();
    for (SessionStatus st : List.of(SessionStatus.FAILED, SessionStatus.BUDGET_EXCEEDED)) {
      ReviewReport stopped = new ReviewReport(ok.sessionId(), ok.packetId(), ok.pluginId(), st, "stopped", ok.model(),
          ok.startedAt(), ok.finishedAt(), List.of(), List.of(), ok.counts(), ok.usage(), ok.trajectoryPath());
      String html = render(stopped, fullTrajectory());
      assertThat(html).as(st.name()).doesNotContain(">Complete<").doesNotContain("class=\"status-tag tag-success\"")
          .contains("<div class=\"page-status\"><span class=\"status-tag tag-neutral\">")
          .contains(">Not checked<");
      // Each document the review listed is "Not checked" too (three documents in PACKET_LOADED).
      assertThat(count(html, "<span>Not checked</span>")).as(st.name()).isEqualTo(1 + 3);
    }
    // With a finding, a stopped review shows that finding's status, and the others stay "Not checked".
    ReviewReport partial = new ReviewReport(ok.sessionId(), ok.packetId(), ok.pluginId(), SessionStatus.FAILED, "x",
        ok.model(), ok.startedAt(), ok.finishedAt(), List.of(ok.findings().get(0)), List.of(), ok.counts(),
        ok.usage(), ok.trajectoryPath());
    String html = render(partial, fullTrajectory());
    assertThat(html).contains("<div class=\"page-status\"><span class=\"status-tag tag-danger\">")
        .doesNotContain(">Complete<");
  }

  @Test
  void theSectionLabelComesFromThePluginNotTheFinding() {
    Finding invented = finding("f-llm", "DC-01", FindingType.INCONSISTENT, FindingStatus.VERIFIED, "ok",
        List.of(Evidence.quote("d2", 1, "q")),
        List.of(new Citation("DC-05:consistency", ReportFixtures.CHUNK, "Invented section label")));
    String html = render(withFindings(fullReport(), List.of(invented)), fullTrajectory());
    String plugin = DAYCARE.orElseThrow().corpus().passage(ReportFixtures.CHUNK).orElseThrow().section();
    assertThat(html).doesNotContain("Invented section label")
        .contains("data-title=\"" + Html.esc(plugin) + "\">" + Html.esc(plugin) + "</button>");
  }

  @Test
  void escapesHostileIdsInPayloadsAndActions() {
    String evil = "\"><script>alert(1)</script><a href=\"javascript:x";
    ReviewReport ok = fullReport();
    Finding f = finding("f" + evil, "DC-01", FindingType.EXPIRED, FindingStatus.VERIFIED, "ok",
        List.of(Evidence.quote("d" + evil, 1, "q")), List.of(citation("DC-01:x" + evil)));
    ReviewReport r = new ReviewReport(ok.sessionId(), ok.packetId(), ok.pluginId(), ok.status(), null, ok.model(),
        ok.startedAt(), ok.finishedAt(), List.of(f), List.of(new org.enrollcheck.core.model.Action("a" + evil,
            "reminder_email", "parent", "body", List.of("f" + evil), org.enrollcheck.core.model.ActionStatus.REJECTED,
            "x")), ok.counts(), ok.usage(), ok.trajectoryPath());
    List<TrajectoryEvent> events = List.of(
        ev(1, "s", EventType.PACKET_LOADED, Map.of("documents", List.of(Map.of("documentId", "d" + evil,
            "declaredType", "t" + evil)))),
        ev(2, "judge", EventType.VERDICT, Map.of("findingId", "f" + evil, "status", "VERIFIED", "by", "judge")),
        ev(3, "s", EventType.FINDING_PROPOSED, Map.of("finding", Map.of("findingId", "f" + evil, "type", "EXPIRED",
            "requirementId", "DC-01" + evil))),
        ev(4, "reviewer", EventType.TOOL_CALL, Map.of("tool", "record_document_fields", "input",
            Map.of("documentId", "d" + evil))),
        ev(5, "approval", EventType.APPROVAL_DECIDED, Map.of("actionId", "a" + evil, "outcome", "REJECTED",
            "decidedBy", "x")));

    String html = render(r, events);

    assertThat(count(html, "<script")).isEqualTo(1);
    assertThat(html).doesNotContain("href=\"javascript").doesNotContain("\"><script>");
    // Element ids and fragment links are built from positions, never from ids in the data.
    assertThat(html).containsPattern("<section class=\"finding-group\" id=\"doc-0\"")
        .contains("<a href=\"#draft-0\">").contains("<section class=\"draft\" id=\"draft-0\"");
  }

  @Test
  void elementIdsDontCollide() {
    ReviewReport ok = fullReport();
    Finding a = finding("fa", "DC-01", FindingType.EXPIRED, FindingStatus.VERIFIED, "ok",
        List.of(Evidence.quote("a", 1, "q")), List.of(citation("DC-01:x")));
    Finding ah = finding("fah", "DC-01", FindingType.EXPIRED, FindingStatus.VERIFIED, "ok",
        List.of(Evidence.quote("a-h", 1, "q")), List.of(citation("DC-01:x")));
    String html = render(withFindings(ok, List.of(a, ah)), List.of());
    Matcher m = Pattern.compile(" id=\"([^\"]+)\"").matcher(html);
    java.util.Set<String> ids = new java.util.HashSet<>();
    while (m.find()) {
      assertThat(ids.add(m.group(1))).as("duplicate id " + m.group(1)).isTrue();
    }
  }

  @Test
  void decidedActionsShowWhenTheyWereDecided() {
    String html = render(fullReport(), fullTrajectory());
    // a1 was decided at seq 8 (START + 8 s).
    assertThat(html).contains(">jordan<br><span class=\"decided-at\">Dec 3, 2026, 12:46:59 AM UTC</span>");
  }

  @Test
  void everyEventTypeHasAPlainLabelAndIcon() {
    for (EventType t : EventType.values()) {
      AuditRows.Row row = AuditRows.base(t);
      assertThat(row.label()).as(t.name()).isNotBlank().doesNotContain("_");
      assertThat(Icons.icon(row.icon())).as(t.name()).startsWith("<svg");
      // A row with an empty payload still renders.
      assertThat(AuditRows.row(ev(1, "x", t, Map.of())).summary()).as(t.name()).isNotNull();
    }
  }

  /** A merged issue row dismissed as one is one audit row naming every issue; an older single-id event still reads. */
  @Test
  void aDismissalOfSeveralIssuesNamesThemAll() {
    assertThat(AuditRows.row(ev(1, "web", EventType.FINDING_DISMISSED, Map.of("findingId", "a", "findingIds",
        java.util.List.of("a", "b"), "user", "dana", "reason", "on file"))).summary())
        .isEqualTo("dana dismissed issues a, b: on file");
    assertThat(AuditRows.row(ev(1, "web", EventType.FINDING_DISMISSED, Map.of("findingId", "a", "user", "dana",
        "reason", "on file"))).summary()).isEqualTo("dana dismissed issue a: on file");
  }
}

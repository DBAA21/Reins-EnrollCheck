package org.enrollcheck.core.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.enrollcheck.core.llm.SchemaValidator;
import org.enrollcheck.core.model.Citation;
import org.enrollcheck.api.model.Evidence;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.api.model.FindingType;
import org.enrollcheck.core.model.Origin;
import org.enrollcheck.core.model.ReviewReport;
import org.enrollcheck.core.model.SessionStatus;
import org.enrollcheck.core.model.Usage;
import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** FR-22: report.json validates against its schema; FR-23: so does a FAILED partial report. */
class ReportSchemaTest {

  @TempDir Path out;

  private static JsonNode schema() throws Exception {
    return Json.mapper().readTree(ReportSchemaTest.class.getClassLoader().getResource(ReportWriter.SCHEMA_RESOURCE));
  }

  private static ReviewReport report(SessionStatus status, String error, List<Finding> findings) {
    return new ReviewReport("s-1", "p-1", "fake-permit", status, error, "fake-model",
        Instant.parse("2026-09-01T10:00:00Z"), Instant.parse("2026-09-01T10:00:05Z"), findings, List.of(),
        Map.of("findings", findings.size()), Usage.NONE, "trajectories/s-1.jsonl");
  }

  private static Finding missing() {
    return new Finding("FP-01:presence#1", "FP-01", "FP-01:presence", FindingType.MISSING, Origin.RULE, "missing",
        List.of(Evidence.absence(List.of("d1"))), List.of(new Citation("FP-01:presence", "c#1", "Section 1")),
        FindingStatus.VERIFIED, "ok");
  }

  @Test
  void completedAndFailedReportsValidate() throws Exception {
    for (var r : List.of(report(SessionStatus.COMPLETED, null, List.of(missing())),
        report(SessionStatus.FAILED, "proposal: LLM_FAILED", List.of()))) {
      Path file = ReportWriter.write(out, r);
      assertThat(SchemaValidator.validate(schema(), Json.mapper().readTree(file.toFile()))).isEmpty();
      assertThat(Json.mapper().readValue(file.toFile(), ReviewReport.class)).isEqualTo(r);
    }
  }

  @Test
  void blankFieldEvidenceValidatesAndRoundTrips() throws Exception {
    var unsigned = new Finding("FP-03:signature#1", "FP-03", "FP-03:signature", FindingType.UNSIGNED, Origin.RULE,
        "not signed", List.of(Evidence.field("d1", "holderSignature", 1), Evidence.field("d2", "holderSignature", null)),
        List.of(new Citation("FP-03:signature", "c#3", "Section 3")), FindingStatus.PROPOSED, null);
    Path file = ReportWriter.write(out, report(SessionStatus.COMPLETED, null, List.of(unsigned)));
    assertThat(SchemaValidator.validate(schema(), Json.mapper().readTree(file.toFile()))).isEmpty();
    assertThat(Json.mapper().readValue(file.toFile(), ReviewReport.class).findings()).containsExactly(unsigned);
  }

  @Test
  void evidenceWithBothQuoteAndFieldFailsTheSchema() throws Exception {
    var both = new Finding("x", "FP-03", null, FindingType.UNSIGNED, Origin.RULE, "d",
        List.of(new Evidence("d1", 1, "q", "holderSignature", null)),
        List.of(new Citation("r", "c#3", "Section 3")), FindingStatus.PROPOSED, null);
    JsonNode json = Json.mapper().valueToTree(report(SessionStatus.COMPLETED, null, List.of(both)));
    assertThat(SchemaValidator.validate(schema(), json)).isNotEmpty();
  }

  @Test
  void aFindingWithoutCitationFailsTheSchema() throws Exception {
    var uncited = new Finding("x", "FP-01", null, FindingType.MISSING, Origin.RULE, "d",
        List.of(Evidence.absence(List.of())), List.of(), FindingStatus.VERIFIED, null);
    JsonNode json = Json.mapper().valueToTree(report(SessionStatus.COMPLETED, null, List.of(uncited)));
    assertThat(SchemaValidator.validate(schema(), json)).isNotEmpty();
  }

  /** FR-10: a finding without its plain-language summary fails the schema. */
  @Test
  void aFindingWithoutSummaryFailsTheSchema() throws Exception {
    var f = new Finding("x", "FP-01", null, FindingType.MISSING, Origin.RULE, "d",
        List.of(Evidence.absence(List.of())), List.of(new Citation("r", "c#1", "Section 1")), FindingStatus.VERIFIED, null);
    var json = (com.fasterxml.jackson.databind.node.ObjectNode) Json.mapper().valueToTree(
        report(SessionStatus.COMPLETED, null, List.of(f)));
    assertThat(SchemaValidator.validate(schema(), json)).isEmpty();
    ((com.fasterxml.jackson.databind.node.ObjectNode) json.get("findings").get(0)).remove("summary");
    assertThat(SchemaValidator.validate(schema(), json)).isNotEmpty();
  }

  /** A report.json written before findings had a summary still loads; the summary is the description. */
  @Test
  void aFindingWithoutSummaryFromAnOlderReportStillLoads() throws Exception {
    String old = """
        {"findingId":"x","requirementId":"FP-01","type":"MISSING","origin":"RULE","description":"Proof of identity is missing",
         "evidence":[{"packetDocuments":["d1"]}],"citations":[{"ruleId":"r","chunkId":"c#1","section":"Section 1"}],
         "status":"VERIFIED"}""";
    var f = Json.mapper().readValue(old, Finding.class);
    assertThat(f.summary()).isEqualTo("Proof of identity is missing");
  }
}

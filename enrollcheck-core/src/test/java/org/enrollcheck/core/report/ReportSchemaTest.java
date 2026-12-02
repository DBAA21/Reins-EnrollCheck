package org.enrollcheck.core.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.enrollcheck.core.llm.SchemaValidator;
import org.enrollcheck.core.model.Citation;
import org.enrollcheck.core.model.Evidence;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.core.model.FindingType;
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
  void aFindingWithoutCitationFailsTheSchema() throws Exception {
    var uncited = new Finding("x", "FP-01", null, FindingType.MISSING, Origin.RULE, "d",
        List.of(Evidence.absence(List.of())), List.of(), FindingStatus.VERIFIED, null);
    JsonNode json = Json.mapper().valueToTree(report(SessionStatus.COMPLETED, null, List.of(uncited)));
    assertThat(SchemaValidator.validate(schema(), json)).isNotEmpty();
  }
}

package org.enrollcheck.plugin.daycare;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import java.nio.file.Path;
import java.util.Map;
import org.enrollcheck.api.model.FindingType;
import org.enrollcheck.api.ApplicantField;
import org.enrollcheck.api.ExtractedDocument;
import org.enrollcheck.api.PacketFacts;
import org.enrollcheck.testkit.PluginTestKit;
import org.enrollcheck.testkit.Outcome;
import org.enrollcheck.testkit.RuleCheck;
import org.junit.jupiter.api.Test;

/** daycare-ma is discoverable and consistent, and the sample packets give the expected rule results. */
class DaycarePluginTest {

  private static final Path SAMPLES = Path.of("samples");

  @Test
  void isDiscoveredAndConsistent() {
    var plugin = PluginTestKit.discover(DaycarePlugin.ID).orElseThrow();
    assertThat(plugin.requirements().requirements()).extracting(r -> r.id())
        .containsExactly("DC-01", "DC-02", "DC-03", "DC-04", "DC-05");
    assertThat(plugin.rules()).extracting(r -> r.ruleId())
        .containsExactly("DC-01:immunization-content", "DC-03:contact-count");
    assertThat(plugin.requirements().displayName()).isEqualTo("Childcare enrollment (Massachusetts)");
    assertThat(plugin.requirements().applicantFields()).extracting(f -> f.id(), f -> f.type(), f -> f.required())
        .containsExactly(
            tuple("childName", ApplicantField.Type.TEXT, true),
            tuple("childDateOfBirth", ApplicantField.Type.DATE, true),
            tuple("enrollmentStartDate", ApplicantField.Type.DATE, true),
            tuple("parentName", ApplicantField.Type.TEXT, true),
            tuple("parentEmail", ApplicantField.Type.EMAIL, true));
    assertThat(plugin.requirements().sensitiveFields()).containsOnlyKeys("childDateOfBirth", "doseDates", "exemptionType");
    assertThat(plugin.actionsRequiringApproval()).singleElement()
        .satisfies(a -> assertThat(a.draftTemplate()).contains("{{findings}}").doesNotContain("{{packetId}}"));
  }

  /** Demo polish P1: the email to the family holds no staff-only note; staff see that note outside the email. */
  @Test
  void theDocumentRequestHasNoStaffOnlyNote() {
    assertThat(new DaycarePlugin().actionsRequiringApproval()).singleElement()
        .satisfies(a -> assertThat(a.draftTemplate()).doesNotContain("staff review").doesNotContain("(This is a draft")
            .endsWith("Program enrollment staff\n"));
  }

  @Test
  void completeSamplePassesEveryRule() throws Exception {
    var packet = PluginTestKit.loadPacket(SAMPLES.resolve("complete"));
    var results = PluginTestKit.runRules(new DaycarePlugin(), new PacketFacts(packet, Facts.completeSample()));
    assertThat(results).allSatisfy(r -> assertThat(r.outcome()).as(r.ruleId()).isEqualTo(Outcome.PASS));
    // DC-01: 3 checks + 1 rule; DC-02: 3 checks; DC-03: 1 check + 1 rule; DC-04: 2 checks; DC-05: 1 check.
    assertThat(results).hasSize(12);
  }

  @Test
  void missingExamSampleFailsOnlyDc02Presence() throws Exception {
    var packet = PluginTestKit.loadPacket(SAMPLES.resolve("missing-exam"));
    Map<String, ExtractedDocument> fields = new java.util.LinkedHashMap<>(Facts.completeSample());
    fields.remove("d3");
    var results = PluginTestKit.runRules(new DaycarePlugin(), new PacketFacts(packet, fields));
    assertThat(results).filteredOn(r -> r.outcome() != Outcome.PASS)
        .extracting(RuleCheck::ruleId, RuleCheck::outcome)
        .containsExactly(
            tuple("DC-02:presence", Outcome.FAIL),
            tuple("DC-02:signature", Outcome.SKIPPED),
            tuple("DC-02:expiry", Outcome.SKIPPED));
    var missing = results.get(results.indexOf(results.stream()
        .filter(r -> r.ruleId().equals("DC-02:presence")).findFirst().orElseThrow())).findings().get(0);
    assertThat(missing.type()).isEqualTo(FindingType.MISSING);
    assertThat(missing.description()).isEqualTo("Physical examination statement is missing from the packet");
    assertThat(missing.citations()).singleElement()
        .satisfies(c -> assertThat(c.section()).isEqualTo("606 CMR 7.04(7) Children’s Records"));
  }

  @Test
  void anExemptionSatisfiesDc01Presence() {
    var facts = Facts.packet().doc("d5", "immunization-exemption", "exemptionType", "religious",
        "signerRole", "parent", "signerSignature", "Casey Sample").build();
    var results = PluginTestKit.runRules(new DaycarePlugin(), facts);
    assertThat(results).filteredOn(r -> r.requirementId().equals("DC-01"))
        .allSatisfy(r -> assertThat(r.outcome()).as(r.ruleId()).isEqualTo(Outcome.PASS));
  }

  @Test
  void anExpiredExamIsReported() {
    var facts = Facts.packet().doc("d3", "physical-exam", "examDate", "2025-08-01",
        "practitionerSignature", "Pat Example").build();
    var exam = PluginTestKit.runRules(new DaycarePlugin(), facts).stream()
        .filter(r -> r.ruleId().equals("DC-02:expiry")).findFirst().orElseThrow();
    assertThat(exam.outcome()).isEqualTo(Outcome.FAIL);
    assertThat(exam.findings()).singleElement().satisfies(f -> assertThat(f.type()).isEqualTo(FindingType.EXPIRED));
  }

  @Test
  void aNameMismatchAcrossDocumentsIsInconsistent() {
    var facts = Facts.packet()
        .doc("d1", "emergency-contacts", "childName", "Jordan Avery Sample", "childDateOfBirth", "2023-05-17")
        .doc("d3", "physical-exam", "childName", "Jordan Avery Simple", "childDateOfBirth", "May 17, 2023").build();
    var dc05 = PluginTestKit.runRules(new DaycarePlugin(), facts).stream()
        .filter(r -> r.ruleId().equals("DC-05:consistency")).findFirst().orElseThrow();
    assertThat(dc05.findings()).singleElement().satisfies(f -> {
      assertThat(f.type()).isEqualTo(FindingType.INCONSISTENT);
      assertThat(f.description()).startsWith("childName differs");
    });
  }
}

package org.enrollcheck.plugin.daycare;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import java.nio.file.Path;
import java.util.Map;
import org.enrollcheck.core.model.FindingType;
import org.enrollcheck.core.packet.ManifestLoader;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.enrollcheck.core.requirements.RuleEngine;
import org.enrollcheck.core.requirements.RuleOutcome;
import org.enrollcheck.core.requirements.RuleResult;
import org.enrollcheck.core.spi.ExtractedDocument;
import org.enrollcheck.core.spi.PacketFacts;
import org.junit.jupiter.api.Test;

/** daycare-ma is discoverable and consistent, and the sample packets give the expected rule results. */
class DaycarePluginTest {

  private static final Path SAMPLES = Path.of("..", "samples", "daycare");

  @Test
  void isDiscoveredAndConsistent() {
    var plugin = PluginRegistry.fromClasspath().find(DaycarePlugin.ID).orElseThrow();
    assertThat(plugin.requirements().requirements()).extracting(r -> r.id())
        .containsExactly("DC-01", "DC-02", "DC-03", "DC-04", "DC-05");
    assertThat(plugin.rules()).extracting(r -> r.ruleId())
        .containsExactly("DC-01:immunization-content", "DC-03:contact-count");
    assertThat(plugin.actionsRequiringApproval()).singleElement()
        .satisfies(a -> assertThat(a.draftTemplate()).contains("{{findings}}").contains("{{packetId}}"));
  }

  @Test
  void completeSamplePassesEveryRule() throws Exception {
    var packet = new ManifestLoader().load(SAMPLES.resolve("complete"));
    var results = new RuleEngine(new DaycarePlugin()).run(new PacketFacts(packet, Facts.completeSample()));
    assertThat(results).allSatisfy(r -> assertThat(r.outcome()).as(r.ruleId()).isEqualTo(RuleOutcome.PASS));
    // DC-01: 3 checks + 1 rule; DC-02: 3 checks; DC-03: 1 check + 1 rule; DC-04: 2 checks; DC-05: 1 check.
    assertThat(results).hasSize(12);
  }

  @Test
  void missingExamSampleFailsOnlyDc02Presence() throws Exception {
    var packet = new ManifestLoader().load(SAMPLES.resolve("missing-exam"));
    Map<String, ExtractedDocument> fields = new java.util.LinkedHashMap<>(Facts.completeSample());
    fields.remove("d3");
    var results = new RuleEngine(new DaycarePlugin()).run(new PacketFacts(packet, fields));
    assertThat(results).filteredOn(r -> r.outcome() != RuleOutcome.PASS)
        .extracting(RuleResult::ruleId, RuleResult::outcome)
        .containsExactly(
            tuple("DC-02:presence", RuleOutcome.FAIL),
            tuple("DC-02:signature", RuleOutcome.SKIPPED),
            tuple("DC-02:expiry", RuleOutcome.SKIPPED));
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
    var results = new RuleEngine(new DaycarePlugin()).run(facts);
    assertThat(results).filteredOn(r -> r.requirementId().equals("DC-01"))
        .allSatisfy(r -> assertThat(r.outcome()).as(r.ruleId()).isEqualTo(RuleOutcome.PASS));
  }

  @Test
  void anExpiredExamIsReported() {
    var facts = Facts.packet().doc("d3", "physical-exam", "examDate", "2025-08-01",
        "practitionerSignature", "Pat Example").build();
    var exam = new RuleEngine(new DaycarePlugin()).run(facts).stream()
        .filter(r -> r.ruleId().equals("DC-02:expiry")).findFirst().orElseThrow();
    assertThat(exam.outcome()).isEqualTo(RuleOutcome.FAIL);
    assertThat(exam.findings()).singleElement().satisfies(f -> assertThat(f.type()).isEqualTo(FindingType.EXPIRED));
  }

  @Test
  void aNameMismatchAcrossDocumentsIsInconsistent() {
    var facts = Facts.packet()
        .doc("d1", "emergency-contacts", "childName", "Jordan Avery Sample", "childDateOfBirth", "2023-05-17")
        .doc("d3", "physical-exam", "childName", "Jordan Avery Simple", "childDateOfBirth", "May 17, 2023").build();
    var dc05 = new RuleEngine(new DaycarePlugin()).run(facts).stream()
        .filter(r -> r.ruleId().equals("DC-05:consistency")).findFirst().orElseThrow();
    assertThat(dc05.findings()).singleElement().satisfies(f -> {
      assertThat(f.type()).isEqualTo(FindingType.INCONSISTENT);
      assertThat(f.description()).startsWith("childName differs");
    });
  }
}

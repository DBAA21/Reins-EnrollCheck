package org.enrollcheck.app.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.enrollcheck.core.model.Citation;
import org.enrollcheck.core.model.Document;
import org.enrollcheck.core.model.Evidence;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.core.model.FindingType;
import org.enrollcheck.core.model.Origin;
import org.enrollcheck.core.model.Packet;
import org.enrollcheck.core.model.Page;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.junit.jupiter.api.Test;

/** SPEC section 9: a claim is supported when its citation resolves and, unless MISSING, its quote is on the page. */
class SupportCheckerTest {

  static final String CHUNK = "eec-606-cmr-7#606-cmr-7-04-7-children-s-records";
  static final String SECTION = "606 CMR 7.04(7) Children’s Records";
  final SupportChecker checker = new SupportChecker(PluginRegistry.fromClasspath().find("daycare-ma").orElseThrow());
  final Packet packet = new Packet("p", "daycare-ma", LocalDate.of(2026, 9, 1), Map.of(), List.of(
      new Document("d3", "physical-exam", "e.md", List.of(new Page(1, "Child's name: Riley Sample\nSignature:  Pat Example")))));

  static Finding finding(FindingType type, String ruleId, String chunk, Evidence e) {
    return new Finding("f", "DC-02", ruleId, type, Origin.RULE, "d", List.of(e), List.of(new Citation(ruleId, chunk, SECTION)),
        FindingStatus.PROPOSED, null);
  }

  @Test
  void aQuoteOnItsPageWithAResolvingCitationIsSupported() {
    assertThat(checker.supported(finding(FindingType.INCONSISTENT, "llm:DC-02", CHUNK,
        Evidence.quote("d3", 1, "signature: pat example")), packet)).isTrue();
  }

  @Test
  void aFabricatedQuoteIsNot() {
    assertThat(checker.supported(finding(FindingType.INCONSISTENT, "llm:DC-02", CHUNK,
        Evidence.quote("d3", 1, "Signature: Dr. Nobody")), packet)).isFalse();
    assertThat(checker.supported(finding(FindingType.INCONSISTENT, "llm:DC-02", CHUNK,
        Evidence.quote("d3", 2, "Riley Sample")), packet)).as("wrong page").isFalse();
  }

  @Test
  void anUnknownChunkOrRuleIsNot() {
    assertThat(checker.supported(finding(FindingType.MISSING, "DC-02:presence", "eec-606-cmr-7#nope",
        Evidence.absence(List.of("d3"))), packet)).isFalse();
    assertThat(checker.supported(finding(FindingType.MISSING, "DC-99:presence", CHUNK,
        Evidence.absence(List.of("d3"))), packet)).isFalse();
  }

  @Test
  void missingNeedsNoQuoteAndABlankFieldNeedsItsDocument() {
    assertThat(checker.supported(finding(FindingType.MISSING, "DC-02:presence", CHUNK,
        Evidence.absence(List.of("d3"))), packet)).isTrue();
    assertThat(checker.supported(finding(FindingType.UNSIGNED, "DC-02:signature", CHUNK,
        Evidence.field("d3", "practitionerSignature", null)), packet)).isTrue();
    assertThat(checker.supported(finding(FindingType.UNSIGNED, "DC-02:signature", CHUNK,
        Evidence.field("d9", "practitionerSignature", null)), packet)).isFalse();
  }

  @Test
  void aFieldPointerWithoutAQuoteSupportsNothingButUnsigned() {
    assertThat(checker.supported(finding(FindingType.EXPIRED, "DC-02:expiry", CHUNK,
        Evidence.field("d3", "examDate", null)), packet)).isFalse();
  }
}

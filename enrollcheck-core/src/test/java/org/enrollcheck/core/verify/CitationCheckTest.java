package org.enrollcheck.core.verify;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.enrollcheck.core.model.Citation;
import org.enrollcheck.core.model.Evidence;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.core.model.FindingType;
import org.enrollcheck.core.model.Origin;
import org.enrollcheck.core.model.Packet;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.TestPackets;
import org.junit.jupiter.api.Test;

/** FR-12 / NFR-02: the code pre-check, one passing and one failing case per problem kind. */
class CitationCheckTest {

  static final String CHUNK = "permit-rules#section-3-requests";
  final FakePlugin plugin = new FakePlugin();
  final Packet packet = TestPackets.missingIdProof(); // d1, page 1: "Holder: Alex Sample\nSigned: Alex Sample"

  static Finding finding(FindingType type, String ruleId, String chunk, Evidence... evidence) {
    return new Finding("f1", "FP-03", ruleId, type, Origin.LLM, "d", List.of(evidence),
        List.of(new Citation(ruleId, chunk, "Section 3 Requests")), FindingStatus.PROPOSED, null);
  }

  @Test
  void aQuoteOnItsPageWithResolvingCitationsPasses() {
    var f = finding(FindingType.INCONSISTENT, "llm:FP-03", CHUNK, Evidence.quote("d1", 1, "signed:   ALEX sample"));
    assertThat(CitationCheck.problems(f, packet, plugin)).isEmpty();
  }

  @Test
  void aFabricatedQuoteFails() {
    var f = finding(FindingType.INCONSISTENT, "llm:FP-03", CHUNK, Evidence.quote("d1", 1, "Signed: Sam Other"));
    assertThat(CitationCheck.problems(f, packet, plugin)).singleElement().asString().contains("is not on page 1");
  }

  @Test
  void aBlankQuoteFails() {
    var f = finding(FindingType.INCONSISTENT, "llm:FP-03", CHUNK, Evidence.quote("d1", 1, "   "));
    assertThat(CitationCheck.problems(f, packet, plugin)).singleElement().asString().contains("empty quote");
  }

  @Test
  void aWrongPageOrUnknownDocumentFails() {
    assertThat(CitationCheck.problems(
        finding(FindingType.INCONSISTENT, "llm:FP-03", CHUNK, Evidence.quote("d1", 2, "Alex Sample")), packet, plugin))
        .singleElement().asString().contains("has no page 2");
    assertThat(CitationCheck.problems(
        finding(FindingType.INCONSISTENT, "llm:FP-03", CHUNK, Evidence.quote("d9", 1, "Alex Sample")), packet, plugin))
        .singleElement().asString().contains("d9 is not in the packet");
  }

  @Test
  void anUnknownChunkOrForeignRuleFails() {
    assertThat(CitationCheck.problems(finding(FindingType.MISSING, "FP-03:presence", "permit-rules#nope",
        Evidence.absence(List.of("d1"))), packet, plugin)).singleElement().asString().contains("not in the corpus");
    assertThat(CitationCheck.problems(finding(FindingType.MISSING, "FP-01:presence", CHUNK,
        Evidence.absence(List.of("d1"))), packet, plugin)).singleElement().asString().contains("does not check FP-03");
  }

  @Test
  void missingRestsOnTheDocumentListButOtherTypesCannot() {
    assertThat(CitationCheck.problems(finding(FindingType.MISSING, "FP-03:presence", CHUNK,
        Evidence.absence(List.of("d1"))), packet, plugin)).isEmpty();
    assertThat(CitationCheck.problems(finding(FindingType.INCONSISTENT, "llm:FP-03", CHUNK,
        Evidence.absence(List.of("d1"))), packet, plugin)).singleElement().asString().contains("document list");
  }

  @Test
  void aBlankFieldPointerSupportsOnlyUnsigned() {
    assertThat(CitationCheck.problems(finding(FindingType.UNSIGNED, "FP-03:signature", CHUNK,
        Evidence.field("d1", "holderSignature", null)), packet, plugin)).isEmpty();
    assertThat(CitationCheck.problems(finding(FindingType.EXPIRED, "FP-03:signature", CHUNK,
        Evidence.field("d1", "holderSignature", null)), packet, plugin)).singleElement().asString().contains("needs a quote");
  }

  @Test
  void noCitationOrEvidenceFails() {
    var bare = new Finding("f1", "FP-03", null, FindingType.MISSING, Origin.LLM, "d", List.of(), List.of(),
        FindingStatus.PROPOSED, null);
    assertThat(CitationCheck.problems(bare, packet, plugin)).containsExactly("no citation", "no evidence");
  }
}

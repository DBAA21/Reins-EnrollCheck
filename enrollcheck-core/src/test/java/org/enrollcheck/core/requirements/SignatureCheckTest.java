package org.enrollcheck.core.requirements;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.core.testkit.ChecksPlugin.doc;
import static org.enrollcheck.core.testkit.ChecksPlugin.facts;

import org.enrollcheck.core.model.Citation;
import org.enrollcheck.core.model.Evidence;
import org.enrollcheck.core.model.FindingType;
import org.enrollcheck.core.model.Packet;
import org.enrollcheck.core.testkit.ChecksPlugin;
import org.junit.jupiter.api.Test;

/** The signature standard check: pass, fail (UNSIGNED), and indeterminate. */
class SignatureCheckTest {

  private final ChecksPlugin plugin = new ChecksPlugin();

  private static Packet packet() {
    return ChecksPlugin.packet("p").document("d1", "form", "Signed: Alex Sample").build();
  }

  @Test
  void passesWhenTheSignatureFieldHasAValue() {
    var r = plugin.run(facts(packet(), doc("d1", "form", "holderSignature", "Alex Sample")), "FC-SIG:signature");
    assertThat(r.outcome()).isEqualTo(RuleOutcome.PASS);
    assertThat(r.findings()).isEmpty();
  }

  @Test
  void failsWithACitedUnsignedFindingWhenBlank() {
    var r = plugin.run(facts(packet(), doc("d1", "form", "holderSignature", null)), "FC-SIG:signature");
    assertThat(r.outcome()).isEqualTo(RuleOutcome.FAIL);
    assertThat(r.findings()).singleElement().satisfies(f -> {
      assertThat(f.type()).isEqualTo(FindingType.UNSIGNED);
      assertThat(f.requirementId()).isEqualTo("FC-SIG");
      assertThat(f.evidence()).containsExactly(Evidence.field("d1", "holderSignature", null));
      assertThat(f.citations()).containsExactly(new Citation("FC-SIG:signature", "check-rules#rule-1", "Rule 1"));
    });
  }

  @Test
  void whitespaceOnlyCountsAsBlank() {
    var r = plugin.run(facts(packet(), doc("d1", "form", "holderSignature", "   ")), "FC-SIG:signature");
    assertThat(r.outcome()).isEqualTo(RuleOutcome.FAIL);
  }

  @Test
  void isIndeterminateWhenTheFieldWasNotExtracted() {
    var r = plugin.run(facts(packet(), doc("d1", "form", "holderName", "Alex")), "FC-SIG:signature");
    assertThat(r.outcome()).isEqualTo(RuleOutcome.INDETERMINATE);
    assertThat(r.findings()).isEmpty();
    assertThat(r.notes()).containsExactly("d1: field holderSignature was not extracted");
  }

  @Test
  void checksEveryDocumentOfTheType() {
    var packet = ChecksPlugin.packet("p").document("d1", "form", "a").document("d2", "form", "b").build();
    var r = plugin.run(facts(packet, doc("d1", "form", "holderSignature", "Alex"),
        doc("d2", "form", "holderSignature", null)), "FC-SIG:signature");
    assertThat(r.findings()).singleElement().satisfies(f -> assertThat(f.evidence().get(0).documentId()).isEqualTo("d2"));
  }
}

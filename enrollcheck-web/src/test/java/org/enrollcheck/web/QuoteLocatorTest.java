package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.enrollcheck.api.model.Evidence;
import org.enrollcheck.api.model.Page;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.api.model.FindingType;
import org.enrollcheck.core.model.Origin;
import org.junit.jupiter.api.Test;

/** The viewer's highlight finds a quote the way the code pre-check does, and gives offsets in the original text. */
class QuoteLocatorTest {

  @Test
  void anExactQuoteIsFound() {
    String text = "Name: Riley\nSigned: no\n";
    var span = QuoteLocator.find(text, "Signed: no").orElseThrow();
    assertThat(text.substring(span.start(), span.end())).isEqualTo("Signed: no");
  }

  @Test
  void caseAndRunsOfWhiteSpaceDontCount() {
    String text = "Header\n\nSignature   of\n  provider:   (blank)\nEnd";
    var span = QuoteLocator.find(text, "signature of provider: (BLANK)").orElseThrow();
    assertThat(text.substring(span.start(), span.end())).isEqualTo("Signature   of\n  provider:   (blank)");
    var padded = QuoteLocator.find(text, "  provider: ").orElseThrow();
    assertThat(text.substring(padded.start(), padded.end())).isEqualTo("provider:");
  }

  @Test
  void aQuoteThatIsNotThereOrIsBlankIsNotFound() {
    assertThat(QuoteLocator.find("Name: Riley", "Name: Jordan")).isEmpty();
    assertThat(QuoteLocator.find("Name: Riley", "   ")).isEmpty();
    assertThat(QuoteLocator.find("Name: Riley", null)).isEmpty();
  }

  @Test
  void onlyQuotesOnThatDocumentAndPageAreHighlighted() {
    Page page = new Page(2, "Exam date: 2025-03-03\nSigned by: (blank)");
    Finding onPage = finding("f1", Evidence.quote("d3", 2, "Exam date: 2025-03-03"));
    Finding otherPage = finding("f2", Evidence.quote("d3", 1, "Exam date: 2025-03-03"));
    Finding otherDoc = finding("f3", Evidence.quote("d1", 2, "Exam date: 2025-03-03"));
    Finding blankField = finding("f4", Evidence.field("d3", "Signed by", 2));
    Finding notThere = finding("f5", Evidence.quote("d3", 2, "Exam date: 2024-01-01"));

    var out = DocumentController.highlights(List.of(onPage, otherPage, otherDoc, blankField, notThere), "d3", page);

    assertThat(out).containsExactly(new DocumentController.Highlight("f1", 0, 21));
  }

  @Test
  void itNormalizesExactlyLikeTheCodePreCheck() {
    // An em space is not white space to the pre-check's \\s, so it isn't here either.
    assertThat(QuoteLocator.find("Signed\u2003by: Lee", "signed by: lee")).isEmpty();
    // A capital I with a dot lowers to two characters; offsets still point at the original text.
    String text = "Name: \u0130lker Sample, signed";
    var span = QuoteLocator.find(text, "\u0130lker sample").orElseThrow();
    assertThat(text.substring(span.start(), span.end())).isEqualTo("\u0130lker Sample");
  }

  @Test
  void withdrawnAndDismissedFindingsAreNotHighlighted() {
    Finding verified = finding("f1", Evidence.quote("d3", 1, "a"));
    Finding rejected = new Finding("f2", "R-1", "r", FindingType.EXPIRED, Origin.LLM, "x",
        List.of(Evidence.quote("d3", 1, "a")), List.of(), FindingStatus.REJECTED, "quote not found");
    Finding dismissed = finding("f3", Evidence.quote("d3", 1, "a"));
    var marks = List.of(new Annotation(Annotation.Kind.DISMISSED, "f3", "dana", java.time.Instant.now(), "wrong"));
    assertThat(DocumentController.shown(List.of(verified, rejected, dismissed), marks)).containsExactly(verified);
  }

  @Test
  void documentTypesWithHealthFieldsAreHiddenWhole() {
    var daycare = org.enrollcheck.core.plugin.PluginRegistry.fromClasspath().find("daycare-ma").orElseThrow()
        .requirements();
    var onboarding = org.enrollcheck.core.plugin.PluginRegistry.fromClasspath().find("onboarding-ma").orElseThrow()
        .requirements();
    assertThat(DocumentController.holdsHealthDetails(daycare, "immunization-record")).isTrue();
    assertThat(DocumentController.holdsHealthDetails(daycare, "emergency-contacts")).isFalse();
    assertThat(DocumentController.holdsHealthDetails(daycare, "untagged")).as("type unknown: hidden").isTrue();
    assertThat(DocumentController.holdsHealthDetails(onboarding, "untagged")).as("no health fields").isFalse();
  }

  private static Finding finding(String id, Evidence e) {
    return new Finding(id, "R-1", "r", FindingType.EXPIRED, Origin.RULE, "x", List.of(e), List.of(),
        FindingStatus.VERIFIED, null);
  }
}

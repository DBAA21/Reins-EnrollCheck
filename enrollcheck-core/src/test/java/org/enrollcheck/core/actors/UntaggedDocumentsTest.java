package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.core.testkit.FakeLlmClient.toolUse;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import java.nio.file.Path;
import org.enrollcheck.api.model.Document;
import org.enrollcheck.core.llm.LlmResponse;
import org.enrollcheck.core.model.ReviewConfig;
import org.enrollcheck.core.model.SessionStatus;
import org.enrollcheck.core.testkit.FakeLlmClient;
import org.enrollcheck.core.testkit.FakePlugin;
import org.enrollcheck.core.testkit.ReviewHarness;
import org.enrollcheck.core.testkit.ReviewerScripts;
import org.enrollcheck.core.testkit.ScriptedApprover;
import org.enrollcheck.core.testkit.TestPackets;
import org.enrollcheck.core.testkit.TestSettings;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** UI-03: a document staff left untagged counts as the type the Reviewer recorded for it. */
class UntaggedDocumentsTest {

  private static final ActorTestKit testKit = ActorTestKit.create();

  @AfterAll
  static void shutdown() {
    testKit.shutdownTestKit();
  }

  @TempDir Path out;

  private static LlmResponse record(String d2Type) {
    return FakeLlmClient.tools(
        toolUse("record_document_fields", "{\"documentId\":\"d1\",\"documentType\":\"request_form\",\"fields\":[]}"),
        toolUse("record_document_fields", "{\"documentId\":\"d2\",\"documentType\":\"" + d2Type + "\",\"fields\":[]}"));
  }

  private org.enrollcheck.core.model.ReviewReport review(String d2Type) {
    var packet = TestPackets.packet("p-untagged")
        .document("d1", "request_form", "Holder: Alex Sample\nSigned: Alex Sample")
        .document("d2", Document.UNTAGGED, "Name: Alex Sample")
        .build();
    var llm = new FakeLlmClient().thenRespond(record(d2Type)).thenRespond(ReviewerScripts.submitNothing());
    return new ReviewHarness(testKit, new FakePlugin(), llm, ScriptedApprover.approving(), TestSettings.create(out))
        .review(packet, ReviewConfig.GROUNDED);
  }

  @Test
  void anUntaggedDocumentTheReviewerClassifiesSatisfiesItsRequirement() {
    var report = review("id_proof");
    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(report.findings()).noneMatch(f -> f.requirementId().equals("FP-01"));
  }

  @Test
  void anUntaggedDocumentTheReviewerCannotClassifyCountsAsNothing() {
    var report = review("unknown");
    assertThat(report.status()).isEqualTo(SessionStatus.COMPLETED);
    assertThat(report.findings()).extracting(f -> f.requirementId() + ":" + f.type()).contains("FP-01:MISSING");
  }
}

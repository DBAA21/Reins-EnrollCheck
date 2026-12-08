package org.enrollcheck.plugin.stub;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.enrollcheck.api.model.Document;
import org.enrollcheck.api.model.FindingType;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.api.model.Page;
import org.enrollcheck.api.PacketFacts;
import org.enrollcheck.testkit.Outcome;
import org.enrollcheck.testkit.PluginTestKit;
import org.junit.jupiter.api.Test;

/** The stub plugin is consistent, discoverable, and its one rule has a passing and a failing case. */
class LibraryCardPluginTest {

  private static Packet packet(String... types) {
    List<Document> docs = new java.util.ArrayList<>();
    for (int i = 0; i < types.length; i++) {
      docs.add(new Document("d" + (i + 1), types[i], "f" + i + ".txt", List.of(new Page(1, "text"))));
    }
    return new Packet("lc-1", LibraryCardPlugin.ID, LocalDate.of(2026, 9, 1), Map.of(), docs);
  }

  @Test
  void isDiscoveredAndConsistent() {
    var found = PluginTestKit.discover(LibraryCardPlugin.ID);
    assertThat(found).isPresent();
    assertThat(found.get().corpus().passages()).hasSize(3);
    assertThat(found.get().requirements().displayName()).isEqualTo("Library card application (example)");
    assertThat(found.get().requirements().applicantFields()).extracting(f -> f.id())
        .containsExactly("applicantName", "residency", "email");
  }

  /** Demo polish P1: the email to the applicant names no packet id. */
  @Test
  void theDocumentRequestNamesNoPacketId() {
    assertThat(new LibraryCardPlugin().actionsRequiringApproval()).singleElement()
        .satisfies(a -> assertThat(a.draftTemplate()).contains("{{findings}}").doesNotContain("{{packetId}}"));
  }

  @Test
  void proofOfAddressPresentPasses() {
    var results = PluginTestKit.runRules(new LibraryCardPlugin(),
        PacketFacts.withoutExtraction(packet("application_form", "proof_of_address")));
    assertThat(results).singleElement().satisfies(r -> assertThat(r.outcome()).isEqualTo(Outcome.PASS));
  }

  @Test
  void proofOfAddressMissingFailsWithCitation() {
    var results = PluginTestKit.runRules(new LibraryCardPlugin(),
        PacketFacts.withoutExtraction(packet("application_form")));
    assertThat(results).singleElement().satisfies(r -> {
      assertThat(r.outcome()).isEqualTo(Outcome.FAIL);
      assertThat(r.findings()).singleElement().satisfies(f -> {
        assertThat(f.type()).isEqualTo(FindingType.MISSING);
        assertThat(f.citations()).singleElement()
            .satisfies(c -> assertThat(c.section()).isEqualTo("2 Proof of address"));
      });
    });
  }
}

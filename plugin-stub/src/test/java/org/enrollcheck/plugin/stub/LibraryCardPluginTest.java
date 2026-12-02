package org.enrollcheck.plugin.stub;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.enrollcheck.core.model.Document;
import org.enrollcheck.core.model.FindingType;
import org.enrollcheck.core.model.Packet;
import org.enrollcheck.core.model.Page;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.enrollcheck.core.requirements.RuleEngine;
import org.enrollcheck.core.requirements.RuleOutcome;
import org.enrollcheck.core.spi.PacketFacts;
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
    var registry = PluginRegistry.fromClasspath();
    assertThat(registry.find(LibraryCardPlugin.ID)).isPresent();
    assertThat(registry.find(LibraryCardPlugin.ID).get().corpus().passages()).hasSize(3);
  }

  @Test
  void proofOfAddressPresentPasses() {
    var results = new RuleEngine(new LibraryCardPlugin())
        .run(PacketFacts.withoutExtraction(packet("application_form", "proof_of_address")));
    assertThat(results).singleElement().satisfies(r -> assertThat(r.outcome()).isEqualTo(RuleOutcome.PASS));
  }

  @Test
  void proofOfAddressMissingFailsWithCitation() {
    var results = new RuleEngine(new LibraryCardPlugin()).run(PacketFacts.withoutExtraction(packet("application_form")));
    assertThat(results).singleElement().satisfies(r -> {
      assertThat(r.outcome()).isEqualTo(RuleOutcome.FAIL);
      assertThat(r.findings()).singleElement().satisfies(f -> {
        assertThat(f.type()).isEqualTo(FindingType.MISSING);
        assertThat(f.citations()).singleElement()
            .satisfies(c -> assertThat(c.section()).isEqualTo("2 Proof of address"));
      });
    });
  }
}

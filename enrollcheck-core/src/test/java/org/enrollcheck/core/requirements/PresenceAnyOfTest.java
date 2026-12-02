package org.enrollcheck.core.requirements;

import static org.assertj.core.api.Assertions.assertThat;

import org.enrollcheck.core.model.FindingType;
import org.enrollcheck.core.spi.PacketFacts;
import org.enrollcheck.core.testkit.ChecksPlugin;
import org.junit.jupiter.api.Test;

/** presence with anyOf: any one of the listed document types satisfies it. */
class PresenceAnyOfTest {

  private final ChecksPlugin plugin = new ChecksPlugin();

  @Test
  void passesWithTheAlternativeType() {
    var packet = ChecksPlugin.packet("p").document("d1", "waiver", "x").build();
    assertThat(plugin.run(PacketFacts.withoutExtraction(packet), "FC-ANY:presence").outcome())
        .isEqualTo(RuleOutcome.PASS);
  }

  @Test
  void failsNamingEveryTypeWhenNoneIsPresent() {
    var packet = ChecksPlugin.packet("p").document("d1", "form", "x").build();
    var r = plugin.run(PacketFacts.withoutExtraction(packet), "FC-ANY:presence");
    assertThat(r.outcome()).isEqualTo(RuleOutcome.FAIL);
    assertThat(r.findings()).singleElement().satisfies(f -> {
      assertThat(f.type()).isEqualTo(FindingType.MISSING);
      assertThat(f.description()).isEqualTo("Member card or Card waiver is missing from the packet");
    });
  }
}

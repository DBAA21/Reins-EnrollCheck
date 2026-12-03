package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.junit.jupiter.api.Test;

/** FR-29: a packet's marked values are found in text, masked in strings and trees, and short values are ignored. */
class SensitiveValuesTest {

  private static StoredPacket packet(Map<String, String> applicant) {
    return new StoredPacket("p-1", "daycare-ma", applicant, java.time.LocalDate.of(2026, 9, 1), List.of(),
        Instant.now(), PacketStatus.DONE, null, null, null, null, Map.of(), null);
  }

  @Test
  void markedApplicantValuesAreFoundAndMasked() {
    var plugin = PluginRegistry.fromClasspath().find("daycare-ma").orElseThrow();
    var sv = SensitiveValues.of(packet(Map.of("childName", "Jordan Sample", "childDateOfBirth", "2023-05-17")), plugin);
    assertThat(sv.in("Date of birth: 2023-05-17")).contains("dob");
    assertThat(sv.in("Jordan Sample")).as("a name is not marked").isEmpty();
    assertThat(sv.mask("born 2023-05-17, named Jordan Sample")).isEqualTo("born ••••, named Jordan Sample");
    assertThat(sv.maskTree(Map.of("documents", List.of(Map.of("text", "DOB 2023-05-17")), "n", 3)))
        .isEqualTo(Map.of("documents", List.of(Map.of("text", "DOB ••••")), "n", 3));
  }

  @Test
  void withNothingMarkedNothingChanges() {
    var plugin = PluginRegistry.fromClasspath().find("daycare-ma").orElseThrow();
    var sv = SensitiveValues.of(packet(Map.of("childName", "Jordan Sample")), plugin);
    assertThat(sv.isEmpty()).isTrue();
    assertThat(sv.mask("born 2023-05-17")).isEqualTo("born 2023-05-17");
  }
}

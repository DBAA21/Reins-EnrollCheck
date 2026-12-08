package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.enrollcheck.core.requirements.OrgRequirement;
import org.enrollcheck.core.requirements.OrgRequirements;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.Test;

/**
 * Review M6: a packet keeps the requirement snapshot its review ran with through every status change and in its stored
 * JSON; a packet stored before organization requirements reads as having none.
 */
class StoredPacketRequirementsTest {

  static final OrgId ORG = OrgId.random();
  static final OrgRequirements CHANGES = OrgRequirements.of(ORG, "library-card", List.of(
      new OrgRequirement.Added("o-1", "ORG-1", "A second proof", "proof_of_address", "policy:doc#1"),
      new OrgRequirement.Tightened("o-2", "LC-09", "expiry", "issueDate", "years", "months", 18, "policy:doc#2")));

  static StoredPacket packet() {
    return new StoredPacket("p-1", "library-card", Map.of("applicantName", "Riley"), LocalDate.of(2026, 12, 1),
        List.of(), Instant.parse("2026-12-01T00:00:00Z"), PacketStatus.UPLOADED, null, null, null, null, Map.of(),
        null, ORG.toString());
  }

  @Test
  void theSnapshotSurvivesEveryTransition() {
    var p = packet().withRequirements(CHANGES);
    var all = List.of(p.reviewing(Instant.now()), p.waitingForApproval("s", "audit:s", Map.of()), p.asRerunOf("p-0"),
        p.withStatus(PacketStatus.DONE), p.finished(PacketStatus.DONE, "s", "audit:s", null, Map.of()));
    assertThat(all).allSatisfy(x -> assertThat(x.orgRequirements()).isEqualTo(CHANGES));
  }

  @Test
  void itRoundTripsAsJsonAndOldPacketsHaveNone() throws Exception {
    var p = packet().withRequirements(CHANGES);
    var back = Json.mapper().readValue(Json.mapper().writeValueAsString(p), StoredPacket.class);
    assertThat(back).isEqualTo(p);
    assertThat(back.orgRequirements()).isEqualTo(CHANGES);

    String old = Json.mapper().writeValueAsString(packet());
    assertThat(old).doesNotContain("requirementChanges");
    assertThat(Json.mapper().readValue(old, StoredPacket.class).orgRequirements()).isEqualTo(OrgRequirements.NONE);
  }
}

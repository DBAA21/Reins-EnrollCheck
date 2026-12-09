package org.enrollcheck.core.action;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.enrollcheck.api.ActionType;
import org.enrollcheck.api.model.FindingType;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.core.model.Origin;
import org.junit.jupiter.api.Test;

/** The document request's draft: the plugin's template filled with the packet id and one line per issue. */
class ActionDraftsTest {

  private static Finding f(String id, String requirementId, FindingType type, String description) {
    return new Finding(id, requirementId, null, type, Origin.RULE, description, List.of(), List.of(),
        FindingStatus.VERIFIED, null);
  }

  private static final Map<String, String> TYPES = Map.of("R-1", "doc_a", "R-2", "doc_a", "R-3", "doc_b");

  @Test
  void theTemplateGetsThePacketIdAndOneLinePerIssue() {
    var t = new ActionType("reminder_email", "holder", "Packet {{packetId}}:\n{{findings}}\nThanks");
    String draft = ActionDrafts.draft(t, "p-1", List.of(f("a", "R-1", FindingType.MISSING, "A is missing"),
        f("b", "R-3", FindingType.EXPIRED, "B expired")), TYPES::get);
    assertThat(draft).isEqualTo("Packet p-1:\n- A is missing\n- B expired\nThanks");
  }

  @Test
  void aDocumentMissingForTwoRequirementsAndRepeatedLinesAreListedOnce() {
    String list = ActionDrafts.list(List.of(f("a", "R-1", FindingType.MISSING, "A is missing"),
        f("b", "R-2", FindingType.MISSING, "A is required"), f("c", "R-3", FindingType.EXPIRED, "B expired"),
        f("d", "R-3", FindingType.EXPIRED, "B expired")), TYPES::get);
    assertThat(list).isEqualTo("- A is missing\n- B expired");
  }

  @Test
  void fewerIssuesGiveAShorterList() {
    String list = ActionDrafts.list(List.of(f("b", "R-3", FindingType.EXPIRED, "B expired")), TYPES::get);
    assertThat(list).isEqualTo("- B expired");
  }
}

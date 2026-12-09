package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.web.KnowledgeTestSupport.json;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.enrollcheck.core.approval.PendingApproval;
import org.enrollcheck.core.store.OrgId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * A merged issue row is dismissed as one (UI-07, DECISIONS "Dismissing an issue revises or withdraws a waiting
 * document request", known limit 3): {@code POST .../findings/{lead}/dismiss} with {@code findingIds} marks every
 * issue all or none, under one FINDING_DISMISSED event, and a waiting document request built from them changes once.
 */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
class BatchDismissTest {

  @Autowired MockMvc mvc;
  @Autowired PacketRepository store;

  private record Setup(MockHttpSession session, String packetId, String actionId, List<String> findingIds) {}

  /** A packet whose one document request asks about the checklist's LC-01 and the organization's added ones (described). */
  private Setup issues(String... added) throws Exception {
    var k = new KnowledgeTestSupport(mvc);
    String tag = UUID.randomUUID().toString().substring(0, 8);
    MockHttpSession a = k.organization("Batch org " + tag, "ada@batch-" + tag + ".example");
    String chunk = k.readyPolicy(a, "library-card", "desk rules.md",
        "# Desk rules\nEvery applicant brings a second, dated proof of address.");
    for (String description : added) {
      mvc.perform(post("/api/admin/requirements").session(a).contentType("application/json")
          .content("{\"type\":\"ADD\",\"pluginId\":\"library-card\",\"description\":\"" + description
              + "\",\"documentType\":\"proof_of_address\",\"policyChunkId\":\"" + chunk + "\"}"))
          .andExpect(status().isCreated());
    }
    String id = k.uploadPacket(a);
    JsonNode p = k.awaitPacket(a, id, Set.of("NEEDS_APPROVAL", "DONE", "FAILED"));
    assertThat(p.get("status").asText()).isEqualTo("NEEDS_APPROVAL");
    assertThat(p.get("actions")).hasSize(1);
    JsonNode action = p.get("actions").get(0);
    List<String> ids = new ArrayList<>();
    action.get("findingIds").forEach(f -> ids.add(f.asText()));
    assertThat(ids).hasSize(1 + added.length).anyMatch(f -> f.startsWith("LC-01"));
    return new Setup(a, id, action.get("actionId").asText(), ids);
  }

  private ResultActions dismiss(MockHttpSession s, String packetId, String lead, List<String> others)
      throws Exception {
    StringBuilder ids = new StringBuilder();
    for (String o : others) {
      ids.append(ids.isEmpty() ? "" : ",").append('"').append(o).append('"');
    }
    return mvc.perform(post("/api/packets/{id}/findings/{f}/dismiss", packetId, lead).session(s)
        .contentType("application/json")
        .content("{\"reason\":\"Both are in the folder\",\"findingIds\":[" + ids + "]}"));
  }

  private JsonNode audit(MockHttpSession s, String packetId) throws Exception {
    return json(mvc.perform(get("/api/packets/" + packetId + "/audit").session(s)).andExpect(status().isOk()));
  }

  private static List<JsonNode> ofType(JsonNode audit, String type) {
    List<JsonNode> out = new ArrayList<>();
    audit.forEach(e -> {
      if (e.get("eventType").asText().equals(type)) {
        out.add(e);
      }
    });
    return out;
  }

  private OrgId orgOf(String packetId) {
    return store.withStatus(List.of(PacketStatus.NEEDS_APPROVAL, PacketStatus.DONE)).stream()
        .filter(p -> p.packetId().equals(packetId)).findFirst().map(p -> OrgId.of(p.orgId())).orElseThrow();
  }

  private List<String> dismissedIds(String packetId) {
    return store.annotations(orgOf(packetId), packetId).stream()
        .filter(a -> a.kind() == Annotation.Kind.DISMISSED).map(Annotation::findingId).toList();
  }

  @Test
  void dismissingEveryIssueAsOneWritesOneDismissalAndOneWithdrawal() throws Exception {
    Setup t = issues("A second proof of address");
    String lead = t.findingIds().get(0);
    String other = t.findingIds().get(1);

    dismiss(t.session(), t.packetId(), lead, List.of(other)).andExpect(status().isNoContent());

    assertThat(dismissedIds(t.packetId())).containsExactlyInAnyOrder(lead, other);
    JsonNode audit = audit(t.session(), t.packetId());
    List<JsonNode> dismissed = ofType(audit, "FINDING_DISMISSED");
    assertThat(dismissed).hasSize(1);
    JsonNode d = dismissed.get(0);
    assertThat(d.get("payload").get("findingId").asText()).isEqualTo(lead);
    assertThat(d.get("payload").get("findingIds")).extracting(JsonNode::asText).containsExactly(lead, other);
    assertThat(d.get("summary").asText())
        .endsWith(" dismissed issues " + lead + ", " + other + ": Both are in the folder");
    assertThat(ofType(audit, "APPROVAL_REVISED")).isEmpty();
    List<JsonNode> withdrawn = ofType(audit, "APPROVAL_WITHDRAWN");
    assertThat(withdrawn).hasSize(1);
    assertThat(withdrawn.get(0).get("payload").get("removedFindingIds")).extracting(JsonNode::asText)
        .containsExactlyInAnyOrder(lead, other);
    assertThat(withdrawn.get(0).get("user").asText()).isEqualTo(d.get("user").asText());
    assertThat(store.approval(orgOf(t.packetId()), t.actionId()).orElseThrow().state())
        .isEqualTo(PendingApproval.State.WITHDRAWN);
  }

  @Test
  void anIssueLeftOverMeansOneRevision() throws Exception {
    Setup t = issues("A second proof of address", "A dated proof of address");
    String lead = t.findingIds().get(0);
    String other = t.findingIds().get(1);
    String kept = t.findingIds().get(2);

    dismiss(t.session(), t.packetId(), lead, List.of(other)).andExpect(status().isNoContent());

    JsonNode audit = audit(t.session(), t.packetId());
    assertThat(ofType(audit, "FINDING_DISMISSED")).hasSize(1);
    assertThat(ofType(audit, "APPROVAL_WITHDRAWN")).isEmpty();
    List<JsonNode> revised = ofType(audit, "APPROVAL_REVISED");
    assertThat(revised).hasSize(1);
    assertThat(revised.get(0).get("payload").get("removedFindingIds")).extracting(JsonNode::asText)
        .containsExactlyInAnyOrder(lead, other);
    PendingApproval row = store.approval(orgOf(t.packetId()), t.actionId()).orElseThrow();
    assertThat(row.state()).isEqualTo(PendingApproval.State.OPEN);
    assertThat(row.action().findingIds()).containsExactly(kept);
  }

  @Test
  void anUnknownOrAlreadyDismissedIssueWritesNothing() throws Exception {
    Setup t = issues("A second proof of address");
    String lead = t.findingIds().get(0);
    String other = t.findingIds().get(1);
    int before = audit(t.session(), t.packetId()).size();

    JsonNode e = json(dismiss(t.session(), t.packetId(), lead, List.of("NOPE-1")).andExpect(status().isNotFound()));
    assertThat(e.get("message").asText()).isEqualTo("Packet " + t.packetId() + " has no issue NOPE-1.");
    dismiss(t.session(), t.packetId(), lead, List.of(" ")).andExpect(status().isBadRequest());
    int reportSize = store.report(orgOf(t.packetId()), t.packetId()).orElseThrow().findings().size();
    List<String> tooMany = new ArrayList<>();
    for (int i = 0; i <= reportSize; i++) {
      tooMany.add(other);
    }
    dismiss(t.session(), t.packetId(), lead, tooMany).andExpect(status().isBadRequest());
    assertThat(dismissedIds(t.packetId())).isEmpty();
    assertThat(audit(t.session(), t.packetId())).hasSize(before);

    // The other issue on its own (no findingIds: the older body), then the row: nothing of the row is written.
    mvc.perform(post("/api/packets/{id}/findings/{f}/dismiss", t.packetId(), other).session(t.session())
        .contentType("application/json").content("{\"reason\":\"on file\"}")).andExpect(status().isNoContent());
    int afterOne = audit(t.session(), t.packetId()).size();
    e = json(dismiss(t.session(), t.packetId(), lead, List.of(other)).andExpect(status().isConflict()));
    assertThat(e.get("message").asText()).isEqualTo("This issue was already dismissed.");
    assertThat(dismissedIds(t.packetId())).containsExactly(other);
    assertThat(audit(t.session(), t.packetId())).hasSize(afterOne);
  }

  @Test
  void aRepeatedIdIsDismissedOnce() throws Exception {
    Setup t = issues("A second proof of address");
    String lead = t.findingIds().get(0);
    String other = t.findingIds().get(1);

    dismiss(t.session(), t.packetId(), lead, List.of(other, lead)).andExpect(status().isNoContent());

    assertThat(dismissedIds(t.packetId())).containsExactlyInAnyOrder(lead, other);
    JsonNode d = ofType(audit(t.session(), t.packetId()), "FINDING_DISMISSED").get(0);
    assertThat(d.get("payload").get("findingIds")).extracting(JsonNode::asText).containsExactly(lead, other);
  }

  @Test
  void anotherOrganizationCanNotDismissTheRow() throws Exception {
    Setup t = issues("A second proof of address");
    var k = new KnowledgeTestSupport(mvc);
    String tag = UUID.randomUUID().toString().substring(0, 8);
    MockHttpSession b = k.organization("Batch other " + tag, "bo@batch-other-" + tag + ".example");

    dismiss(b, t.packetId(), t.findingIds().get(0), List.of(t.findingIds().get(1))).andExpect(status().isNotFound());

    assertThat(dismissedIds(t.packetId())).isEmpty();
    assertThat(ofType(audit(t.session(), t.packetId()), "FINDING_DISMISSED")).isEmpty();
    assertThat(store.approval(orgOf(t.packetId()), t.actionId()).orElseThrow().state())
        .isEqualTo(PendingApproval.State.OPEN);
  }
}

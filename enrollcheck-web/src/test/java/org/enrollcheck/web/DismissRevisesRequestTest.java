package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.web.KnowledgeTestSupport.json;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.enrollcheck.core.approval.PendingApproval;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.store.OrgId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Dismissing an issue (UI-07) changes the document request built from it while nobody has decided on it: with issues
 * left it asks only about those, its draft rebuilt; with none left it is withdrawn (hidden, audit log only, the packet
 * is done). A decided request never changes; another organization can't touch it; a decision on a request that still
 * asks about a dismissed issue is refused and the request brought up to date (safety net).
 *
 * <p>The packet gets two issues for the same request: the checklist's LC-01 and the organization's added ORG-1.
 */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
class DismissRevisesRequestTest {

  @Autowired MockMvc mvc;
  @Autowired PacketRepository store;

  /** An organization whose packet gets two issues in one document request. */
  private record Setup(MockHttpSession session, String packetId, String actionId, List<String> findingIds) {}

  private Setup twoIssues() throws Exception {
    var k = new KnowledgeTestSupport(mvc);
    String tag = UUID.randomUUID().toString().substring(0, 8);
    MockHttpSession a = k.organization("Dismiss org " + tag, "ada@dismiss-" + tag + ".example");
    String chunk = k.readyPolicy(a, "library-card", "desk rules.md",
        "# Desk rules\nEvery applicant brings a second proof of address.");
    mvc.perform(post("/api/admin/requirements").session(a).contentType("application/json")
        .content("{\"type\":\"ADD\",\"pluginId\":\"library-card\",\"description\":\"A second proof of address\","
            + "\"documentType\":\"proof_of_address\",\"policyChunkId\":\"" + chunk + "\"}"))
        .andExpect(status().isCreated());
    String id = k.uploadPacket(a);
    JsonNode p = k.awaitPacket(a, id, Set.of("NEEDS_APPROVAL", "DONE", "FAILED"));
    assertThat(p.get("status").asText()).isEqualTo("NEEDS_APPROVAL");
    assertThat(p.get("actions")).hasSize(1);
    JsonNode action = p.get("actions").get(0);
    List<String> ids = new ArrayList<>();
    action.get("findingIds").forEach(f -> ids.add(f.asText()));
    assertThat(ids).hasSize(2).anyMatch(f -> f.startsWith("LC-01")).anyMatch(f -> f.startsWith("ORG-1"));
    return new Setup(a, id, action.get("actionId").asText(), ids);
  }

  private void dismiss(MockHttpSession s, String packetId, String findingId) throws Exception {
    mvc.perform(post("/api/packets/{id}/findings/{f}/dismiss", packetId, findingId).session(s)
        .contentType("application/json").content("{\"reason\":\"It is on file after all\"}"))
        .andExpect(status().isNoContent());
  }

  private JsonNode inApprovals(MockHttpSession s, String actionId) throws Exception {
    for (JsonNode a : json(mvc.perform(get("/api/approvals").session(s)).andExpect(status().isOk()))) {
      if (a.get("actionId").asText().equals(actionId)) {
        return a;
      }
    }
    return null;
  }

  private JsonNode audit(MockHttpSession s, String packetId) throws Exception {
    return json(mvc.perform(get("/api/packets/" + packetId + "/audit").session(s)).andExpect(status().isOk()));
  }

  private static List<String> types(JsonNode audit) {
    List<String> out = new ArrayList<>();
    audit.forEach(e -> out.add(e.get("eventType").asText()));
    return out;
  }

  private static JsonNode last(JsonNode audit, String type) {
    JsonNode found = null;
    for (JsonNode e : audit) {
      if (e.get("eventType").asText().equals(type)) {
        found = e;
      }
    }
    return found;
  }

  private OrgId orgOf(String packetId) {
    return store.withStatus(List.of(PacketStatus.NEEDS_APPROVAL, PacketStatus.DONE)).stream()
        .filter(p -> p.packetId().equals(packetId)).findFirst().map(p -> OrgId.of(p.orgId())).orElseThrow();
  }

  @Test
  void dismissingOneOfTwoIssuesRevisesTheWaitingRequest() throws Exception {
    Setup t = twoIssues();
    String lc = t.findingIds().stream().filter(f -> f.startsWith("LC-01")).findFirst().orElseThrow();
    String org1 = t.findingIds().stream().filter(f -> f.startsWith("ORG-1")).findFirst().orElseThrow();
    OrgId orgId = orgOf(t.packetId());
    Finding kept = store.report(orgId, t.packetId()).orElseThrow().findings().stream()
        .filter(f -> f.findingId().equals(org1)).findFirst().orElseThrow();

    dismiss(t.session(), t.packetId(), lc);

    JsonNode a = inApprovals(t.session(), t.actionId());
    assertThat(a).isNotNull();
    assertThat(a.get("status").asText()).isEqualTo("PENDING_APPROVAL");
    assertThat(a.get("findingIds")).extracting(JsonNode::asText).containsExactly(org1);
    assertThat(a.get("findingLabels")).extracting(l -> l.get("findingId").asText()).containsExactly(org1);
    assertThat(a.get("body").asText()).contains("- " + kept.description());
    PendingApproval row = store.approval(orgId, t.actionId()).orElseThrow();
    assertThat(row.state()).isEqualTo(PendingApproval.State.OPEN);
    assertThat(row.action().draft()).isEqualTo(a.get("body").asText());

    JsonNode audit = audit(t.session(), t.packetId());
    List<String> types = types(audit);
    assertThat(types.subList(types.size() - 2, types.size())).containsExactly("FINDING_DISMISSED", "APPROVAL_REVISED");
    JsonNode revised = last(audit, "APPROVAL_REVISED");
    assertThat(revised.get("user").asText()).isEqualTo(last(audit, "FINDING_DISMISSED").get("user").asText());
    assertThat(revised.get("summary").asText())
        .isEqualTo("Document request updated: it no longer asks about issue " + lc);
    assertThat(revised.get("payload").get("removedFindingIds")).extracting(JsonNode::asText).containsExactly(lc);

    // Approving it saves the revised draft.
    mvc.perform(post("/api/approvals/" + t.actionId()).session(t.session()).contentType("application/json")
        .content("{\"decision\":\"APPROVE\"}")).andExpect(status().isOk());
    new KnowledgeTestSupport(mvc).awaitPacket(t.session(), t.packetId(), Set.of("DONE"));
    JsonNode outbox = json(mvc.perform(get("/api/outbox").session(t.session())).andExpect(status().isOk()));
    JsonNode saved = null;
    for (JsonNode o : outbox) {
      if (o.get("actionId").asText().equals(t.actionId())) {
        saved = o;
      }
    }
    assertThat(saved).isNotNull();
    assertThat(saved.get("body").asText()).isEqualTo(row.action().draft());
  }

  @Test
  void dismissingEveryIssueWithdrawsTheRequest() throws Exception {
    Setup t = twoIssues();
    for (String f : t.findingIds()) {
      dismiss(t.session(), t.packetId(), f);
    }

    assertThat(inApprovals(t.session(), t.actionId())).isNull();
    JsonNode p = new KnowledgeTestSupport(mvc).awaitPacket(t.session(), t.packetId(), Set.of("DONE"));
    assertThat(p.get("actions")).isEmpty();
    assertThat(store.approval(orgOf(t.packetId()), t.actionId()).orElseThrow().state())
        .isEqualTo(PendingApproval.State.WITHDRAWN);

    JsonNode e = json(mvc.perform(post("/api/approvals/" + t.actionId()).session(t.session())
        .contentType("application/json").content("{\"decision\":\"APPROVE\"}")).andExpect(status().isConflict()));
    assertThat(e.get("message").asText()).isEqualTo(ApprovalController.WITHDRAWN);
    JsonNode outbox = json(mvc.perform(get("/api/outbox").session(t.session())).andExpect(status().isOk()));
    assertThat(outbox.findValuesAsText("actionId")).doesNotContain(t.actionId());

    JsonNode audit = audit(t.session(), t.packetId());
    List<String> types = types(audit);
    assertThat(types).containsSubsequence("FINDING_DISMISSED", "APPROVAL_REVISED", "FINDING_DISMISSED",
        "APPROVAL_WITHDRAWN");
    assertThat(types).doesNotContain("APPROVAL_DECIDED", "ACTION_EXECUTED");
    assertThat(last(audit, "APPROVAL_WITHDRAWN").get("summary").asText()).isEqualTo(
        "Document request withdrawn: every issue it asked about was dismissed. Nothing was saved to the outbox");
  }

  @Test
  void aDecidedRequestNeverChanges() throws Exception {
    Setup t = twoIssues();
    mvc.perform(post("/api/approvals/" + t.actionId()).session(t.session()).contentType("application/json")
        .content("{\"decision\":\"APPROVE\"}")).andExpect(status().isOk());
    new KnowledgeTestSupport(mvc).awaitPacket(t.session(), t.packetId(), Set.of("DONE"));
    OrgId orgId = orgOf(t.packetId());
    PendingApproval before = store.approval(orgId, t.actionId()).orElseThrow();

    dismiss(t.session(), t.packetId(), t.findingIds().get(0));

    PendingApproval after = store.approval(orgId, t.actionId()).orElseThrow();
    assertThat(after).isEqualTo(before);
    assertThat(after.action().findingIds()).containsExactlyElementsOf(t.findingIds());
    assertThat(types(audit(t.session(), t.packetId()))).doesNotContain("APPROVAL_REVISED", "APPROVAL_WITHDRAWN");
  }

  @Test
  void anotherOrganizationCanNotDismissAndTheRequestStaysAsItIs() throws Exception {
    Setup t = twoIssues();
    var k = new KnowledgeTestSupport(mvc);
    String tag = UUID.randomUUID().toString().substring(0, 8);
    MockHttpSession b = k.organization("Dismiss other " + tag, "bo@dismiss-other-" + tag + ".example");

    mvc.perform(post("/api/packets/{id}/findings/{f}/dismiss", t.packetId(), t.findingIds().get(0)).session(b)
        .contentType("application/json").content("{\"reason\":\"x\"}")).andExpect(status().isNotFound());

    JsonNode a = inApprovals(t.session(), t.actionId());
    assertThat(a.get("findingIds")).extracting(JsonNode::asText).containsExactlyElementsOf(t.findingIds());
    assertThat(inApprovals(b, t.actionId())).isNull();
    assertThat(types(audit(t.session(), t.packetId()))).doesNotContain("FINDING_DISMISSED", "APPROVAL_REVISED");
  }

  /** The dismissal's revision didn't happen (here: the mark written without it); deciding brings it up to date. */
  @Test
  void aDecisionOnARequestThatStillAsksAboutADismissedIssueIsRefusedAndTheRequestRevised() throws Exception {
    Setup t = twoIssues();
    OrgId orgId = orgOf(t.packetId());
    StoredPacket s = store.find(orgId, t.packetId()).orElseThrow();
    String gone = t.findingIds().get(0);
    var event = store.appendToAudit(orgId, s, EventType.FINDING_DISMISSED,
        Map.of("findingId", gone, "user", "sam", "reason", "on file"));
    store.annotate(orgId, t.packetId(), new Annotation(Annotation.Kind.DISMISSED, gone, "sam", event.timestamp(),
        "on file"));

    JsonNode e = json(mvc.perform(post("/api/approvals/" + t.actionId()).session(t.session())
        .contentType("application/json").content("{\"decision\":\"APPROVE\"}")).andExpect(status().isConflict()));
    assertThat(e.get("message").asText()).isEqualTo(ApprovalController.CHANGED);

    PendingApproval row = store.approval(orgId, t.actionId()).orElseThrow();
    assertThat(row.state()).isEqualTo(PendingApproval.State.OPEN);
    assertThat(row.action().findingIds()).containsExactly(t.findingIds().get(1));
    JsonNode revised = last(audit(t.session(), t.packetId()), "APPROVAL_REVISED");
    assertThat(revised.get("user").asText()).isEqualTo("sam");
    assertThat(types(audit(t.session(), t.packetId()))).doesNotContain("APPROVAL_DECIDED");

    // Looked at again, it can be decided.
    mvc.perform(post("/api/approvals/" + t.actionId()).session(t.session()).contentType("application/json")
        .content("{\"decision\":\"REJECT\",\"reason\":\"test\"}")).andExpect(status().isOk());
  }

  /** A rejection saves nothing, so the safety net lets it through even while the request asks about a dismissed issue. */
  @Test
  void aRejectionGoesThroughTheSafetyNet() throws Exception {
    Setup t = twoIssues();
    OrgId orgId = orgOf(t.packetId());
    StoredPacket s = store.find(orgId, t.packetId()).orElseThrow();
    String gone = t.findingIds().get(0);
    var event = store.appendToAudit(orgId, s, EventType.FINDING_DISMISSED,
        Map.of("findingId", gone, "user", "sam", "reason", "on file"));
    store.annotate(orgId, t.packetId(), new Annotation(Annotation.Kind.DISMISSED, gone, "sam", event.timestamp(),
        "on file"));

    mvc.perform(post("/api/approvals/" + t.actionId()).session(t.session()).contentType("application/json")
        .content("{\"decision\":\"REJECT\",\"reason\":\"not needed\"}")).andExpect(status().isOk());
    assertThat(store.approval(orgId, t.actionId()).orElseThrow().state()).isEqualTo(PendingApproval.State.REJECTED);
  }

  /** FR-25: a request withdrawn because its packet failed is hidden as well, not shown as waiting. */
  @Test
  void aRequestWithdrawnForAFailedReviewIsHidden() throws Exception {
    Setup t = twoIssues();
    OrgId orgId = orgOf(t.packetId());
    assertThat(store.withdraw(store.approval(orgId, t.actionId()).orElseThrow(), "test")).isTrue();

    assertThat(inApprovals(t.session(), t.actionId())).isNull();
    JsonNode p = json(mvc.perform(get("/api/packets/" + t.packetId()).session(t.session())).andExpect(status().isOk()));
    assertThat(p.get("actions")).isEmpty();
    JsonNode e = json(mvc.perform(post("/api/approvals/" + t.actionId()).session(t.session())
        .contentType("application/json").content("{\"decision\":\"APPROVE\"}")).andExpect(status().isConflict()));
    assertThat(e.get("message").asText()).isEqualTo(ApprovalController.WITHDRAWN);
  }
}

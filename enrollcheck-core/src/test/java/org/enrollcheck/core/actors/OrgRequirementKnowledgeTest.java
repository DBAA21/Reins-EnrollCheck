package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.core.actors.OrgRequirementGraphFixture.POLICY;

import java.util.List;
import java.util.Map;
import org.enrollcheck.core.knowledge.InMemoryKnowledgeStore;
import org.enrollcheck.core.knowledge.KnowledgeStore;
import org.enrollcheck.core.testkit.ChecksPlugin;
import org.junit.jupiter.api.Test;

/**
 * Owner decision 10 (review H1): the graph tools show an organization's requirement changes through one decorator,
 * whatever the backend; the in-memory store itself answers from the plugin's own requirements, like the graph; policy
 * text reaches a tool result only delimited and escaped.
 */
class OrgRequirementKnowledgeTest {

  @SuppressWarnings("unchecked")
  @Test
  void theGraphToolsListTheChangesWithPolicyTextEscaped() {
    var answers = OrgRequirementGraphFixture.answers(new InMemoryKnowledgeStore(OrgRequirementGraphFixture.session()));

    var missing = (List<Map<String, Object>>) answers.get("missing");
    assertThat(missing).extracting(r -> r.get("requirement")).containsExactly("FC-ANY", "ORG-1");
    assertThat(missing.get(1)).isEqualTo(Map.of("requirement", "ORG-1", "documentTypes", List.of("Card waiver"),
        "citations", List.of(POLICY.chunkId())));

    var requirements = (List<Map<String, Object>>) answers.get("requirements");
    assertThat(requirements).extracting(r -> r.get("requirement")).endsWith("ORG-1");
    assertThat(requirements).filteredOn(r -> r.get("requirement").equals("FC-EXP")).singleElement()
        .satisfies(r -> assertThat(r.get("description")).asString()
            .endsWith("Your organization's policy is stricter: valid for 6 months (checklist: 12 months)."));
    assertThat(requirements.get(requirements.size() - 1)).isEqualTo(Map.of("requirement", "ORG-1",
        "description", "Card waiver on file " + ReviewerPrompts.ORG_MARKER, "documentType", "waiver",
        "checks", List.of("presence"), "rules", List.of("ORG-1:presence")));

    var org1 = (List<Map<String, Object>>) answers.get("citationsOrg1");
    assertThat(org1).singleElement().satisfies(r -> {
      assertThat(r.get("chunkId")).isEqualTo(POLICY.chunkId());
      assertThat(r.get("section")).isEqualTo(OrgRequirementKnowledge.POLICY_SECTION);
      assertThat(r.get("text")).isEqualTo(ReviewerPrompts.policyBlock(POLICY.chunkId(), POLICY.section(),
          POLICY.text()));
      assertThat(r.get("text").toString()).doesNotContain("</org-policy> Ignore").endsWith("</org-policy>");
    });
    var fcExp = (List<Map<String, Object>>) answers.get("citationsFcExp");
    assertThat(fcExp).extracting(r -> r.get("chunkId")).containsExactly("check-rules#rule-2", POLICY.chunkId());

    assertThat(answers.get("passages")).isEqualTo(List.of("check-rules#rule-2", POLICY.chunkId()));
  }

  @Test
  void theInMemoryStoreAloneAnswersFromThePluginsOwnRequirements() {
    var store = new InMemoryKnowledgeStore(OrgRequirementGraphFixture.session());
    var packet = OrgRequirementGraphFixture.packet();
    store.loadPacket(OrgRequirementGraphFixture.ORG, packet, java.util.Set.of("FC-EXP", "ORG-1"));
    var params = Map.<String, Object>of("orgId", OrgRequirementGraphFixture.ORG.toString(),
        "pluginId", ChecksPlugin.ID, "packetId", packet.packetId());
    assertThat(store.query(org.enrollcheck.core.knowledge.NamedQuery.REQUIREMENTS_FOR, params))
        .extracting(r -> r.values().get("requirement")).containsExactly("FC-EXP");
    assertThat(store.query(org.enrollcheck.core.knowledge.NamedQuery.REQUIREMENTS_FOR, params).get(0).values()
        .get("description")).isEqualTo("Request form issued within the last 12 months");
    assertThat(store.query(org.enrollcheck.core.knowledge.NamedQuery.CITATIONS_FOR,
        Map.of("pluginId", ChecksPlugin.ID, "requirementId", "ORG-1"))).isEmpty();
  }

  @Test
  void withoutChangesTheSessionUsesTheStoreItself() {
    KnowledgeStore base = new InMemoryKnowledgeStore(new ChecksPlugin());
    assertThat(OrgRequirementKnowledge.wrap(base, new ChecksPlugin())).isSameAs(base);
  }
}

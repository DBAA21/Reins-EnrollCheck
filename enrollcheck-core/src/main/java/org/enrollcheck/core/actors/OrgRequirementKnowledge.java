package org.enrollcheck.core.actors;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.enrollcheck.api.DocumentTypeDef;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.api.Passage;
import org.enrollcheck.api.Requirement;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.core.knowledge.GraphRow;
import org.enrollcheck.core.knowledge.KnowledgeScope;
import org.enrollcheck.core.knowledge.KnowledgeStore;
import org.enrollcheck.core.knowledge.NamedQuery;
import org.enrollcheck.core.knowledge.PluginGraph;
import org.enrollcheck.core.knowledge.ScoredPassage;
import org.enrollcheck.core.plugin.ScopedPlugin;
import org.enrollcheck.core.requirements.OrgRequirement;
import org.enrollcheck.core.requirements.OrgRequirements;
import org.enrollcheck.core.store.OrgId;

/**
 * One session's knowledge store with its organization's requirement changes (KL-04, KL-05), the same way for every
 * backend: the stores answer from the plugin's own requirements (the graph holds only those), and this adds what the
 * session's snapshot changes. Retrieval for an added or tightened requirement also returns the policy passage it
 * cites; {@code missing_documents} and {@code requirements_for} list added requirements (marked as added by the
 * organization) and tightened descriptions; {@code citations_for} returns the cited policy passage, delimited, escaped
 * and capped like every policy text a model reads ({@link ReviewerPrompts#policyBlock}). Memory only: nothing is
 * written to the graph. Without changes the session uses the store itself.
 */
final class OrgRequirementKnowledge implements KnowledgeStore {

  /** What {@code citations_for} names a policy passage's section: the section text is the organization's own. */
  static final String POLICY_SECTION = "Your organization's policy";

  private final KnowledgeStore store;
  private final EnrollCheckPlugin plugin;
  private final Map<String, Packet> packets = new ConcurrentHashMap<>();
  private final Map<String, Set<String>> applicable = new ConcurrentHashMap<>();

  private OrgRequirementKnowledge(KnowledgeStore store, EnrollCheckPlugin plugin) {
    this.store = store;
    this.plugin = plugin;
  }

  /** {@code store} for a session whose plugin carries requirement changes; otherwise {@code store} itself. */
  static KnowledgeStore wrap(KnowledgeStore store, EnrollCheckPlugin sessionPlugin) {
    return ScopedPlugin.requirementsOf(sessionPlugin).isEmpty() ? store
        : new OrgRequirementKnowledge(store, sessionPlugin);
  }

  /** The policy passage an added requirement cites, or the one behind a tightened check that applies. */
  private List<String> citedPolicies(String requirementId) {
    List<String> out = new ArrayList<>();
    for (OrgRequirement c : ScopedPlugin.mergedOf(plugin).applied()) {
      if (c.requirementId().equals(requirementId) && !out.contains(c.policyChunkId())) {
        out.add(c.policyChunkId());
      }
    }
    return out;
  }

  private boolean ownsPlugin(String pluginId) {
    return plugin.id().equals(pluginId);
  }

  @Override
  public List<ScoredPassage> passagesFor(String pluginId, Set<String> requirementIds) {
    List<ScoredPassage> out = new ArrayList<>(store.passagesFor(pluginId, requirementIds));
    if (!ownsPlugin(pluginId)) {
      return out;
    }
    Set<String> seen = new LinkedHashSet<>();
    out.forEach(sp -> seen.add(sp.passage().chunkId()));
    for (String id : policiesCitedBy(requirementIds)) {
      if (seen.add(id)) {
        plugin.corpus().passage(id).ifPresent(p -> out.add(new ScoredPassage(p, 1.0)));
      }
    }
    return List.copyOf(out);
  }

  private Set<String> policiesCitedBy(Set<String> requirementIds) {
    Set<String> ids = new LinkedHashSet<>();
    for (Requirement r : plugin.requirements().requirements()) {
      if (requirementIds.contains(r.id())) {
        ids.addAll(citedPolicies(r.id()));
      }
    }
    return ids;
  }

  /** The top policy passages, minus the ones {@link #passagesFor} already returns for these requirements. */
  @Override
  public List<ScoredPassage> policiesFor(KnowledgeScope scope, String pluginId, Set<String> requirementIds, int k) {
    Set<String> cited = ownsPlugin(pluginId) ? policiesCitedBy(requirementIds) : Set.of();
    return store.policiesFor(scope, pluginId, requirementIds, k).stream()
        .filter(sp -> !cited.contains(sp.passage().chunkId())).toList();
  }

  @Override
  public List<ScoredPassage> search(String pluginId, String text, int k) {
    return store.search(pluginId, text, k);
  }

  @Override
  public List<ScoredPassage> search(KnowledgeScope scope, String pluginId, String text, int k) {
    return store.search(scope, pluginId, text, k);
  }

  @Override
  public List<ScoredPassage> searchPolicies(KnowledgeScope scope, String pluginId, String text, int k) {
    return store.searchPolicies(scope, pluginId, text, k);
  }

  @Override
  public List<ScoredPassage> neighbors(String pluginId, String chunkId) {
    return store.neighbors(pluginId, chunkId);
  }

  /** The graph keeps the plugin's requirements only (an added requirement has no node); this keeps the packet. */
  @Override
  public void loadPacket(OrgId orgId, Packet packet, Set<String> applicableRequirementIds) {
    store.loadPacket(orgId, packet, applicableRequirementIds);
    if (ownsPlugin(packet.pluginId())) {
      packets.put(key(orgId.toString(), packet.packetId()), packet);
      applicable.put(key(orgId.toString(), packet.packetId()), Set.copyOf(applicableRequirementIds));
    }
  }

  private static String key(String orgId, String packetId) {
    return orgId + "|" + packetId;
  }

  @Override
  public List<GraphRow> query(NamedQuery query, Map<String, Object> params) {
    List<GraphRow> rows = store.query(query, params);
    if (!ownsPlugin(String.valueOf(params.get("pluginId")))) {
      return rows;
    }
    return switch (query) {
      case MISSING_DOCUMENTS -> missingDocuments(rows, key(String.valueOf(params.get("orgId")),
          String.valueOf(params.get("packetId"))));
      case REQUIREMENTS_FOR -> requirementsFor(rows, key(String.valueOf(params.get("orgId")),
          String.valueOf(params.get("packetId"))));
      case CITATIONS_FOR -> citationsFor(rows, String.valueOf(params.get("requirementId")));
      default -> rows;
    };
  }

  /** The added requirements that apply to the packet, in number order. */
  private List<Requirement> added(String packetKey) {
    Set<String> ids = applicable.getOrDefault(packetKey, Set.of());
    return plugin.requirements().requirements().stream()
        .filter(r -> OrgRequirements.isOrgId(r.id()) && ids.contains(r.id())).toList();
  }

  private List<GraphRow> missingDocuments(List<GraphRow> rows, String packetKey) {
    Packet packet = packets.get(packetKey);
    if (packet == null) {
      return rows;
    }
    List<GraphRow> out = new ArrayList<>(rows);
    for (Requirement r : added(packetKey)) {
      List<String> types = PluginGraph.requiredTypes(r);
      if (types.isEmpty() || types.stream().anyMatch(t -> !packet.documentsOfType(t).isEmpty())) {
        continue;
      }
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("requirement", r.id());
      row.put("documentTypes", types.stream()
          .map(t -> plugin.requirements().documentType(t).map(DocumentTypeDef::label).orElse(t)).toList());
      row.put("citations", r.citations());
      out.add(new GraphRow(row));
    }
    return out;
  }

  private List<GraphRow> requirementsFor(List<GraphRow> rows, String packetKey) {
    if (!packets.containsKey(packetKey)) {
      return rows;
    }
    var merged = plugin.requirements();
    List<GraphRow> out = new ArrayList<>();
    for (GraphRow row : rows) {
      String id = String.valueOf(row.values().get("requirement"));
      var r = merged.requirement(id);
      if (r.isPresent() && !citedPolicies(id).isEmpty()) {
        Map<String, Object> values = new LinkedHashMap<>(row.values());
        values.put("description", r.get().description());
        out.add(new GraphRow(values));
      } else {
        out.add(row);
      }
    }
    for (Requirement r : added(packetKey)) {
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("requirement", r.id());
      row.put("description", ReviewerPrompts.describe(r));
      row.put("documentType", r.documentType());
      row.put("checks", PluginGraph.checkKinds(r));
      row.put("rules", PluginGraph.ruleIds(plugin, r));
      out.add(new GraphRow(row));
    }
    return out;
  }

  private List<GraphRow> citationsFor(List<GraphRow> rows, String requirementId) {
    List<String> policies = citedPolicies(requirementId);
    if (policies.isEmpty()) {
      return rows;
    }
    List<GraphRow> out = new ArrayList<>(rows);
    for (String id : policies) {
      Passage p = plugin.corpus().passage(id).orElse(null);
      if (p != null) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("chunkId", p.chunkId());
        row.put("section", POLICY_SECTION);
        row.put("text", ReviewerPrompts.policyBlock(p.chunkId(), p.section(), p.text()));
        out.add(new GraphRow(row));
      }
    }
    return out;
  }
}

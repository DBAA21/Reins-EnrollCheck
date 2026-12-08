package org.enrollcheck.core.knowledge;

import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.enrollcheck.api.model.Packet;
import org.enrollcheck.api.DocumentTypeDef;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.api.Passage;
import org.enrollcheck.api.Requirement;
import org.enrollcheck.core.plugin.ScopedPlugin;

/**
 * Keeps one plugin's corpus and the loaded packets in memory, answering the same named queries as
 * the Neo4j store. Search scores passages by the share of query terms they contain. Used without
 * Neo4j (unit tests, {@code --store memory}). Organization policies come from the session's
 * {@link ScopedPlugin} snapshot, and only for the organization and ids of the scope (KL-03). Requirements are the
 * plugin's own, as in the graph.
 */
public final class InMemoryKnowledgeStore implements KnowledgeStore {

  private final EnrollCheckPlugin plugin;
  private final Map<String, Packet> packets = new ConcurrentHashMap<>();
  private final Map<String, Set<String>> applicable = new ConcurrentHashMap<>();

  public InMemoryKnowledgeStore(EnrollCheckPlugin plugin) {
    this.plugin = plugin;
  }

  @Override
  public List<ScoredPassage> passagesFor(String pluginId, Set<String> requirementIds) {
    if (!plugin.id().equals(pluginId)) {
      return List.of();
    }
    Map<String, ScoredPassage> out = new LinkedHashMap<>();
    for (Requirement r : requirements().requirements()) {
      if (!requirementIds.contains(r.id())) {
        continue;
      }
      for (String chunkId : r.citations()) {
        plugin.corpus().passage(chunkId).ifPresent(p -> out.putIfAbsent(chunkId, new ScoredPassage(p, 1.0)));
      }
    }
    return List.copyOf(out.values());
  }

  @Override
  public List<ScoredPassage> search(String pluginId, String text, int k) {
    if (!plugin.id().equals(pluginId) || k <= 0) {
      return List.of();
    }
    Set<String> terms = terms(text);
    if (terms.isEmpty()) {
      return List.of();
    }
    return regulations().stream()
        .map(p -> new ScoredPassage(p, score(terms, p)))
        .filter(sp -> sp.score() > 0)
        .sorted(Comparator.comparingDouble(ScoredPassage::score).reversed()
            .thenComparing(sp -> sp.passage().chunkId()))
        .limit(k)
        .toList();
  }

  @Override
  public List<ScoredPassage> searchPolicies(KnowledgeScope scope, String pluginId, String text, int k) {
    if (!plugin.id().equals(pluginId) || k <= 0 || !scope.hasPolicies() || text == null) {
      return List.of();
    }
    OrgKnowledge own = ScopedPlugin.knowledgeOf(plugin);
    if (own.isEmpty() || !own.orgId().equals(scope.orgId())) {
      return List.of();
    }
    Set<String> terms = terms(text);
    if (terms.isEmpty()) {
      return List.of();
    }
    return own.passages().stream()
        .filter(p -> scope.allowedPolicyIds().contains(p.chunkId()))
        .map(p -> new ScoredPassage(p, score(terms, p)))
        .filter(sp -> sp.score() > 0)
        .sorted(Comparator.comparingDouble(ScoredPassage::score).reversed()
            .thenComparing(sp -> sp.passage().chunkId()))
        .limit(k)
        .toList();
  }

  @Override
  public List<ScoredPassage> policiesFor(KnowledgeScope scope, String pluginId, Set<String> requirementIds, int k) {
    return searchPolicies(scope, pluginId, KnowledgeStore.requirementsText(ScopedPlugin.bare(plugin), requirementIds), k);
  }

  /**
   * The plugin's own requirements, never a session's merged ones: organization requirement changes reach the graph
   * tools through the session's decorator, the same way for this store and Neo4j (KL-04).
   */
  private org.enrollcheck.api.RequirementSet requirements() {
    return ScopedPlugin.bare(plugin).requirements();
  }

  /** The shared regulation passages: a session's plugin also carries its organization's policies (ScopedPlugin). */
  private List<Passage> regulations() {
    return plugin.corpus().passages().stream()
        .filter(p -> PassageScope.of(p.chunkId()) == PassageScope.SHARED).toList();
  }

  @Override
  public List<ScoredPassage> neighbors(String pluginId, String chunkId) {
    if (!plugin.id().equals(pluginId)) {
      return List.of();
    }
    List<Passage> all = regulations();
    for (int i = 0; i < all.size(); i++) {
      if (!all.get(i).chunkId().equals(chunkId)) {
        continue;
      }
      String source = PluginGraph.source(chunkId);
      var out = new java.util.ArrayList<ScoredPassage>();
      if (i > 0 && PluginGraph.source(all.get(i - 1).chunkId()).equals(source)) {
        out.add(new ScoredPassage(all.get(i - 1), 0));
      }
      if (i + 1 < all.size() && PluginGraph.source(all.get(i + 1).chunkId()).equals(source)) {
        out.add(new ScoredPassage(all.get(i + 1), 0));
      }
      return List.copyOf(out);
    }
    return List.of();
  }

  @Override
  public void loadPacket(org.enrollcheck.core.store.OrgId orgId, Packet packet, Set<String> applicableRequirementIds) {
    if (packet.pluginId().equals(plugin.id())) {
      packets.put(key(orgId.toString(), packet.packetId()), packet);
      applicable.put(key(orgId.toString(), packet.packetId()), Set.copyOf(applicableRequirementIds));
    }
  }

  /** TI-04: packets are kept per organization, like the graph's packet keys. */
  private static String key(String orgId, String packetId) {
    return orgId + "|" + packetId;
  }

  @Override
  public List<GraphRow> query(NamedQuery query, Map<String, Object> params) {
    KnowledgeStore.checkToolQuery(query, params);
    if (!plugin.id().equals(params.get("pluginId"))) {
      return List.of();
    }
    return switch (query) {
      case MISSING_DOCUMENTS -> missingDocuments(key((String) params.get("orgId"), (String) params.get("packetId")));
      case REQUIREMENTS_FOR -> requirementsFor(key((String) params.get("orgId"), (String) params.get("packetId")));
      case CITATIONS_FOR -> citationsFor((String) params.get("requirementId"));
      default -> throw new IllegalArgumentException(query + " is not a tool query");
    };
  }

  private List<Requirement> subjectTo(String packetId) {
    Set<String> ids = applicable.getOrDefault(packetId, Set.of());
    return requirements().requirements().stream().filter(r -> ids.contains(r.id()))
        .sorted(Comparator.comparing(Requirement::id)).toList();
  }

  private List<GraphRow> missingDocuments(String packetId) {
    Packet packet = packets.get(packetId);
    if (packet == null) {
      return List.of();
    }
    var out = new java.util.ArrayList<GraphRow>();
    for (Requirement r : subjectTo(packetId)) {
      List<String> types = PluginGraph.requiredTypes(r);
      if (types.isEmpty() || types.stream().anyMatch(t -> !packet.documentsOfType(t).isEmpty())) {
        continue;
      }
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("requirement", r.id());
      row.put("documentTypes", types.stream()
          .map(t -> requirements().documentType(t).map(DocumentTypeDef::label).orElse(t)).toList());
      row.put("citations", sections(r));
      out.add(new GraphRow(row));
    }
    return out;
  }

  private List<GraphRow> requirementsFor(String packetId) {
    if (!packets.containsKey(packetId)) {
      return List.of();
    }
    return subjectTo(packetId).stream().map(r -> {
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("requirement", r.id());
      row.put("description", r.description());
      row.put("documentType", r.documentType());
      row.put("checks", PluginGraph.checkKinds(r));
      row.put("rules", PluginGraph.ruleIds(plugin, r));
      return new GraphRow(row);
    }).toList();
  }

  private List<GraphRow> citationsFor(String requirementId) {
    return requirements().requirement(requirementId).stream()
        .flatMap(r -> r.citations().stream().sorted())
        .map(id -> plugin.corpus().passage(id).orElseThrow())
        .map(p -> new GraphRow(Map.of("chunkId", p.chunkId(), "section", p.section(), "text", p.text())))
        .toList();
  }

  private List<String> sections(Requirement r) {
    return r.citations().stream().map(id -> plugin.corpus().passage(id).map(Passage::section).orElse(id)).toList();
  }

  private static double score(Set<String> terms, Passage p) {
    Set<String> words = terms(p.section() + " " + p.text());
    long hits = terms.stream().filter(words::contains).count();
    return (double) hits / terms.size();
  }

  private static Set<String> terms(String text) {
    return Arrays.stream(text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+"))
        .filter(w -> w.length() > 2)
        .collect(Collectors.toSet());
  }
}

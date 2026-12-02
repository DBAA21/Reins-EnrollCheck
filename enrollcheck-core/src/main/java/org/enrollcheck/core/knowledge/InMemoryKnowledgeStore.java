package org.enrollcheck.core.knowledge;

import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.enrollcheck.core.spi.EnrollCheckPlugin;
import org.enrollcheck.core.spi.Passage;
import org.enrollcheck.core.spi.Requirement;

/**
 * Keeps one plugin's corpus in memory. Search scores passages by the share of query terms they
 * contain. Used in M1 and in unit tests; the vector index replaces it in M2.
 */
public final class InMemoryKnowledgeStore implements KnowledgeStore {

  private final EnrollCheckPlugin plugin;

  public InMemoryKnowledgeStore(EnrollCheckPlugin plugin) {
    this.plugin = plugin;
  }

  @Override
  public List<ScoredPassage> passagesFor(String pluginId, Set<String> requirementIds) {
    if (!plugin.id().equals(pluginId)) {
      return List.of();
    }
    Map<String, ScoredPassage> out = new LinkedHashMap<>();
    for (Requirement r : plugin.requirements().requirements()) {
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
    return plugin.corpus().passages().stream()
        .map(p -> new ScoredPassage(p, score(terms, p)))
        .filter(sp -> sp.score() > 0)
        .sorted(Comparator.comparingDouble(ScoredPassage::score).reversed()
            .thenComparing(sp -> sp.passage().chunkId()))
        .limit(k)
        .toList();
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

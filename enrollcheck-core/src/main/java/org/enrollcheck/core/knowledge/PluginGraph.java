package org.enrollcheck.core.knowledge;

import java.util.ArrayList;
import java.util.List;
import org.enrollcheck.core.spi.CheckSpec;
import org.enrollcheck.core.spi.EnrollCheckPlugin;
import org.enrollcheck.core.spi.Requirement;
import org.enrollcheck.core.spi.ReviewRule;

/**
 * How a plugin maps onto the graph of SPEC section 6, shared by the Neo4j ingest and the in-memory
 * store so both answer the named queries the same way.
 */
public final class PluginGraph {

  private PluginGraph() {}

  /**
   * The document types a requirement REQUIRES: those its presence check asks for (several with
   * anyOf). A requirement without a presence check requires no document (missingDocuments skips it).
   */
  @SuppressWarnings("unchecked")
  public static List<String> requiredTypes(Requirement r) {
    for (CheckSpec c : r.checks()) {
      if (c.kind().equals("presence")) {
        return c.params().containsKey("anyOf") ? List.copyOf((List<String>) c.params().get("anyOf"))
            : List.of(r.documentType());
      }
    }
    return List.of();
  }

  /** The rule ids that CHECK a requirement: one per standard check, then the plugin's own rules. */
  public static List<String> ruleIds(EnrollCheckPlugin plugin, Requirement r) {
    List<String> out = new ArrayList<>();
    r.checks().forEach(c -> out.add(r.id() + ":" + c.kind()));
    plugin.rules().stream().filter(x -> x.requirementId().equals(r.id())).map(ReviewRule::ruleId).forEach(out::add);
    return out;
  }

  public static List<String> checkKinds(Requirement r) {
    return r.checks().stream().map(CheckSpec::kind).toList();
  }

  /** The source a passage came from: the chunkId prefix before '#'. NEXT edges stay within a source. */
  public static String source(String chunkId) {
    int hash = chunkId.indexOf('#');
    return hash < 0 ? chunkId : chunkId.substring(0, hash);
  }
}

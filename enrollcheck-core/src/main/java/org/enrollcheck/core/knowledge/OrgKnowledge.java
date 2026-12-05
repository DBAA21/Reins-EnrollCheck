package org.enrollcheck.core.knowledge;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.enrollcheck.api.Passage;
import org.enrollcheck.core.store.OrgId;

/**
 * One organization's Ready policy passages for one plugin, taken when a packet is submitted (KL-03). A review sees
 * this snapshot and nothing else of the organization's knowledge: a document indexed or removed while the review runs
 * doesn't change it. {@link #NONE} (no organization knowledge) is what the CLI, the evaluation harness and every
 * review without policies use; with it, a review behaves exactly as before organization knowledge existed.
 */
public record OrgKnowledge(OrgId orgId, String pluginId, List<Passage> passages) {

  /** No organization knowledge. Fits every organization and plugin. */
  public static final OrgKnowledge NONE = new OrgKnowledge(null, null, List.of());

  public OrgKnowledge {
    passages = List.copyOf(passages);
    if (!passages.isEmpty()) {
      Objects.requireNonNull(orgId, "orgId");
      Objects.requireNonNull(pluginId, "pluginId");
    }
    Set<String> seen = new java.util.HashSet<>();
    for (Passage p : passages) {
      if (!PassageScope.isPolicy(p.chunkId())) {
        throw new IllegalArgumentException("an organization passage id starts with "
            + PassageScope.POLICY_PREFIX + ": " + p.chunkId());
      }
      if (!seen.add(p.chunkId())) {
        throw new IllegalArgumentException("duplicate policy passage " + p.chunkId());
      }
    }
  }

  public static OrgKnowledge of(OrgId orgId, String pluginId, List<Passage> passages) {
    return passages.isEmpty() ? NONE : new OrgKnowledge(orgId, pluginId, passages);
  }

  public boolean isEmpty() {
    return passages.isEmpty();
  }

  /** The citable policy passage ids, in order. */
  public Set<String> passageIds() {
    Set<String> out = new LinkedHashSet<>();
    passages.forEach(p -> out.add(p.chunkId()));
    return out;
  }

  /** Whether a session of {@code sessionOrg} on {@code sessionPlugin} may use this snapshot. NONE fits every one. */
  public boolean fits(OrgId sessionOrg, String sessionPlugin) {
    return isEmpty() || (orgId.equals(sessionOrg) && pluginId.equals(sessionPlugin));
  }
}

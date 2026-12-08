package org.enrollcheck.core.requirements;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.enrollcheck.core.store.OrgId;

/**
 * One organization's requirement changes for one plugin (KL-04, KL-05), read when a packet is submitted. A review sees
 * this snapshot and nothing else: a change made or undone while it runs doesn't affect it, and the packet keeps the
 * snapshot so its report is shown with the same requirements later. {@link #NONE} (no changes) is what the CLI, the
 * evaluation harness and every review without changes use; with it a review behaves exactly as before.
 */
public record OrgRequirements(OrgId orgId, String pluginId, List<OrgRequirement> changes) {

  /** No changes. Fits every organization and plugin. */
  public static final OrgRequirements NONE = new OrgRequirements(null, null, List.of());

  /**
   * Reserved requirement id prefix of requirements an organization adds: {@code ORG-<n>}. A plugin's requirement ids
   * may not use it (PluginRegistry rejects them).
   */
  public static final String PREFIX = "ORG-";

  public OrgRequirements {
    changes = List.copyOf(changes);
    if (!changes.isEmpty()) {
      Objects.requireNonNull(orgId, "orgId");
      Objects.requireNonNull(pluginId, "pluginId");
    }
    Set<String> ids = new HashSet<>();
    Set<String> added = new HashSet<>();
    for (OrgRequirement c : changes) {
      if (!ids.add(c.overrideId())) {
        throw new IllegalArgumentException("duplicate requirement change " + c.overrideId());
      }
      if (c instanceof OrgRequirement.Added a && !added.add(a.requirementId())) {
        throw new IllegalArgumentException("duplicate added requirement " + a.requirementId());
      }
    }
  }

  public static OrgRequirements of(OrgId orgId, String pluginId, List<OrgRequirement> changes) {
    return changes.isEmpty() ? NONE : new OrgRequirements(orgId, pluginId, changes);
  }

  public boolean isEmpty() {
    return changes.isEmpty();
  }

  /** Whether a session of {@code sessionOrg} on {@code sessionPlugin} may use this snapshot. NONE fits every one. */
  public boolean fits(OrgId sessionOrg, String sessionPlugin) {
    return isEmpty() || (orgId.equals(sessionOrg) && pluginId.equals(sessionPlugin));
  }

  /** The policy passages the changes cite, in order. */
  public Set<String> citedPassageIds() {
    Set<String> out = new LinkedHashSet<>();
    changes.forEach(c -> out.add(c.policyChunkId()));
    return out;
  }

  /** Whether {@code requirementId} is one an organization added ({@code ORG-<n>}, n from 1). */
  public static boolean isOrgId(String requirementId) {
    return requirementId != null && requirementId.matches("ORG-[1-9][0-9]{0,8}");
  }

  /** {@code ORG-<n>}. */
  public static String orgId(int n) {
    if (n < 1) {
      throw new IllegalArgumentException("added requirements are numbered from 1");
    }
    return PREFIX + n;
  }

  /** The n of {@code ORG-<n>}. */
  public static int number(String requirementId) {
    if (!isOrgId(requirementId)) {
      throw new IllegalArgumentException("not an added requirement id: " + requirementId);
    }
    return Integer.parseInt(requirementId.substring(PREFIX.length()));
  }
}

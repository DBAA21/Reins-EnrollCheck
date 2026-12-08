package org.enrollcheck.core.plugin;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.Set;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.api.Requirement;
import org.enrollcheck.api.ReviewRule;

/**
 * Finds plugins on the classpath with ServiceLoader (FR-02) and checks each one is consistent: its
 * requirements name its own id, every citation resolves in its corpus, and every rule points to a
 * known requirement. A corpus chunkId may not start with the reserved {@code policy:} prefix of organization
 * policies ({@link org.enrollcheck.core.knowledge.PassageScope#POLICY_PREFIX}), a requirement id may not start with
 * the reserved {@code ORG-} prefix of organization requirements, and a session's {@link ScopedPlugin} is never
 * registered.
 */
public final class PluginRegistry {

  private final Map<String, EnrollCheckPlugin> plugins;

  public PluginRegistry(Iterable<EnrollCheckPlugin> found) {
    Map<String, EnrollCheckPlugin> byId = new LinkedHashMap<>();
    for (EnrollCheckPlugin p : found) {
      validate(p);
      if (byId.putIfAbsent(p.id(), p) != null) {
        throw new IllegalStateException("two plugins share the id " + p.id());
      }
    }
    this.plugins = Map.copyOf(byId);
  }

  public static PluginRegistry fromClasspath() {
    return new PluginRegistry(ServiceLoader.load(EnrollCheckPlugin.class));
  }

  public Optional<EnrollCheckPlugin> find(String pluginId) {
    return Optional.ofNullable(plugins.get(pluginId));
  }

  public Set<String> ids() {
    return plugins.keySet();
  }

  static void validate(EnrollCheckPlugin p) {
    List<String> problems = new ArrayList<>();
    if (p instanceof ScopedPlugin) {
      problems.add("a session's scoped plugin can't be registered");
    }
    for (var passage : p.corpus().passages()) {
      if (org.enrollcheck.core.knowledge.PassageScope.isPolicy(passage.chunkId())) {
        problems.add("chunk " + passage.chunkId() + " uses the reserved prefix "
            + org.enrollcheck.core.knowledge.PassageScope.POLICY_PREFIX);
      }
    }
    var set = p.requirements();
    if (!p.id().equals(set.pluginId())) {
      problems.add("requirements.yaml names plugin '" + set.pluginId() + "'");
    }
    for (Requirement r : set.requirements()) {
      if (r.id().startsWith(org.enrollcheck.core.requirements.OrgRequirements.PREFIX)) {
        // KL-04: ORG-<n> names a requirement an organization added; a plugin may not use the prefix.
        problems.add("requirement " + r.id() + " uses the reserved prefix "
            + org.enrollcheck.core.requirements.OrgRequirements.PREFIX);
      }
      for (String chunkId : r.citations()) {
        if (p.corpus().passage(chunkId).isEmpty()) {
          problems.add("requirement " + r.id() + " cites unknown chunk " + chunkId);
        }
      }
    }
    Set<String> ruleIds = new HashSet<>();
    for (ReviewRule rule : p.rules()) {
      if (!ruleIds.add(rule.ruleId())) {
        problems.add("duplicate rule id " + rule.ruleId());
      }
      if (set.requirement(rule.requirementId()).isEmpty()) {
        problems.add("rule " + rule.ruleId() + " points to unknown requirement " + rule.requirementId());
      }
    }
    if (!problems.isEmpty()) {
      throw new IllegalStateException("plugin " + p.id() + " is inconsistent: " + String.join("; ", problems));
    }
  }
}

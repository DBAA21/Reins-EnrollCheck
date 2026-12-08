package org.enrollcheck.core.plugin;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.enrollcheck.api.ActionType;
import org.enrollcheck.api.BusinessCalendar;
import org.enrollcheck.api.Corpus;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.api.RequirementSet;
import org.enrollcheck.api.ReviewRule;
import org.enrollcheck.core.knowledge.KnowledgeScope;
import org.enrollcheck.core.knowledge.OrgKnowledge;
import org.enrollcheck.core.requirements.OrgRequirements;
import org.enrollcheck.core.requirements.RequirementMerge;
import org.enrollcheck.core.store.OrgId;

/**
 * One session's view of a plugin (KL-03, KL-04, KL-05): the plugin, with its corpus extended by the organization's
 * policy passages from the session's {@link OrgKnowledge} snapshot, and its requirements merged with the organization's
 * requirement changes from the session's {@link OrgRequirements} snapshot ({@link RequirementMerge}). Everything that
 * reads {@code plugin.corpus()} or {@code plugin.requirements()} (Reviewer, Judge, RuleEngine, CitationCheck, the
 * prompts) then sees the organization's own policies and requirements and no other organization's, without a
 * plugin-api change. Built once per session, by the ReviewSupervisor; the merged corpus and requirements are computed
 * once here. Every other method delegates to the plugin, default methods included.
 *
 * <p>Never registered and never ingested: CorpusIngestor refuses it, so one organization's policies can't be
 * published to the shared corpus.
 */
public final class ScopedPlugin implements EnrollCheckPlugin {

  private final EnrollCheckPlugin plugin;
  private final OrgKnowledge knowledge;
  private final OrgRequirements requirements;
  private final Corpus corpus;
  private final RequirementMerge.Merged merged;

  private ScopedPlugin(EnrollCheckPlugin plugin, OrgKnowledge knowledge, OrgRequirements requirements) {
    this.plugin = plugin;
    this.knowledge = knowledge;
    this.requirements = requirements;
    this.corpus = knowledge.isEmpty() ? plugin.corpus()
        : Corpus.merge(List.of(plugin.corpus(), new Corpus(knowledge.passages())));
    this.merged = RequirementMerge.apply(plugin.requirements(), requirements);
  }

  /**
   * The plugin as one session of {@code orgId} sees it. With no knowledge, the plugin itself (a review then behaves
   * exactly as before). A snapshot of another organization or another plugin is refused.
   */
  public static EnrollCheckPlugin of(EnrollCheckPlugin plugin, OrgId orgId, OrgKnowledge knowledge) {
    return of(plugin, orgId, knowledge, OrgRequirements.NONE);
  }

  /**
   * The plugin as one session of {@code orgId} sees it, with the organization's knowledge and requirement changes.
   * With neither, the plugin itself. A snapshot of another organization or another plugin is refused.
   */
  public static EnrollCheckPlugin of(EnrollCheckPlugin plugin, OrgId orgId, OrgKnowledge knowledge,
      OrgRequirements requirements) {
    Objects.requireNonNull(plugin, "plugin");
    Objects.requireNonNull(knowledge, "knowledge");
    Objects.requireNonNull(requirements, "requirements");
    if (plugin instanceof ScopedPlugin) {
      throw new IllegalArgumentException("plugin " + plugin.id() + " is already scoped to an organization");
    }
    if (!knowledge.fits(orgId, plugin.id())) {
      throw new IllegalArgumentException("the knowledge snapshot is for another organization or checklist");
    }
    if (!requirements.fits(orgId, plugin.id())) {
      throw new IllegalArgumentException("the requirement snapshot is for another organization or checklist");
    }
    return knowledge.isEmpty() && requirements.isEmpty() ? plugin : new ScopedPlugin(plugin, knowledge, requirements);
  }

  /**
   * For read-only views of a stored review (the packet page, marking a finding reviewed): the plugin with the
   * requirement changes the review ran with, so an added requirement has its name, checklist row and rules. Without
   * changes, the plugin itself.
   */
  public static EnrollCheckPlugin forView(EnrollCheckPlugin plugin, OrgRequirements requirements) {
    Objects.requireNonNull(plugin, "plugin");
    if (plugin instanceof ScopedPlugin s) {
      plugin = s.plugin;
    }
    if (requirements.isEmpty()) {
      return plugin;
    }
    if (!requirements.pluginId().equals(plugin.id())) {
      throw new IllegalArgumentException("the requirement snapshot is for another checklist");
    }
    return new ScopedPlugin(plugin, OrgKnowledge.NONE, requirements);
  }

  /** The organization knowledge a session plugin carries; NONE for an unscoped plugin. */
  public static OrgKnowledge knowledgeOf(EnrollCheckPlugin plugin) {
    return plugin instanceof ScopedPlugin s ? s.knowledge : OrgKnowledge.NONE;
  }

  /** The organization requirement changes a session plugin carries; NONE for an unscoped plugin. */
  public static OrgRequirements requirementsOf(EnrollCheckPlugin plugin) {
    return plugin instanceof ScopedPlugin s ? s.requirements : OrgRequirements.NONE;
  }

  /** How the plugin's requirements were merged with the organization's changes; nothing applied when unscoped. */
  public static RequirementMerge.Merged mergedOf(EnrollCheckPlugin plugin) {
    return plugin instanceof ScopedPlugin s ? s.merged
        : RequirementMerge.apply(plugin.requirements(), OrgRequirements.NONE);
  }

  /** The plugin underneath a session plugin; the plugin itself when unscoped. */
  public static EnrollCheckPlugin bare(EnrollCheckPlugin plugin) {
    return plugin instanceof ScopedPlugin s ? s.plugin : plugin;
  }

  /** Whether the session plugin carries organization policies. */
  public static boolean hasPolicies(EnrollCheckPlugin plugin) {
    return !knowledgeOf(plugin).isEmpty();
  }

  /** The retrieval scope of a session of {@code orgId} on this plugin. */
  public static KnowledgeScope scopeOf(OrgId orgId, EnrollCheckPlugin plugin) {
    return KnowledgeScope.of(orgId, knowledgeOf(plugin));
  }

  /** The plugin underneath. */
  public EnrollCheckPlugin plugin() {
    return plugin;
  }

  public OrgKnowledge knowledge() {
    return knowledge;
  }

  public OrgRequirements orgRequirements() {
    return requirements;
  }

  @Override
  public String id() {
    return plugin.id();
  }

  /** The plugin's requirements with the organization's changes applied (the plugin's own without changes). */
  @Override
  public RequirementSet requirements() {
    return merged.set();
  }

  @Override
  public List<ReviewRule> rules() {
    return plugin.rules();
  }

  /** The plugin's regulation passages, then the organization's policy passages. */
  @Override
  public Corpus corpus() {
    return corpus;
  }

  @Override
  public Set<ActionType> actionsRequiringApproval() {
    return plugin.actionsRequiringApproval();
  }

  @Override
  public BusinessCalendar calendar() {
    return plugin.calendar();
  }

  @Override
  public String toString() {
    return "ScopedPlugin[" + plugin.id() + ", " + knowledge.passages().size() + " policy passages, "
        + requirements.changes().size() + " requirement changes]";
  }
}

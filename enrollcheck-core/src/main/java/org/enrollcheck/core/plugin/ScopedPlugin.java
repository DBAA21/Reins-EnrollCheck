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
import org.enrollcheck.core.store.OrgId;

/**
 * One session's view of a plugin (KL-03): the plugin, with its corpus extended by the organization's policy passages
 * from the session's {@link OrgKnowledge} snapshot. Everything that reads {@code plugin.corpus()} (Reviewer, Judge,
 * CitationCheck, the prompts) then accepts the organization's own policy citations and rejects any other
 * organization's, without a plugin-api change. Built once per session, by the ReviewSupervisor; the merged corpus is
 * computed once here. Every other method delegates to the plugin, default methods included.
 *
 * <p>Never registered and never ingested: CorpusIngestor refuses it, so one organization's policies can't be
 * published to the shared corpus.
 */
public final class ScopedPlugin implements EnrollCheckPlugin {

  private final EnrollCheckPlugin plugin;
  private final OrgKnowledge knowledge;
  private final Corpus corpus;

  private ScopedPlugin(EnrollCheckPlugin plugin, OrgKnowledge knowledge) {
    this.plugin = plugin;
    this.knowledge = knowledge;
    this.corpus = Corpus.merge(List.of(plugin.corpus(), new Corpus(knowledge.passages())));
  }

  /**
   * The plugin as one session of {@code orgId} sees it. With no knowledge, the plugin itself (a review then behaves
   * exactly as before). A snapshot of another organization or another plugin is refused.
   */
  public static EnrollCheckPlugin of(EnrollCheckPlugin plugin, OrgId orgId, OrgKnowledge knowledge) {
    Objects.requireNonNull(plugin, "plugin");
    Objects.requireNonNull(knowledge, "knowledge");
    if (plugin instanceof ScopedPlugin) {
      throw new IllegalArgumentException("plugin " + plugin.id() + " is already scoped to an organization");
    }
    if (!knowledge.fits(orgId, plugin.id())) {
      throw new IllegalArgumentException("the knowledge snapshot is for another organization or checklist");
    }
    return knowledge.isEmpty() ? plugin : new ScopedPlugin(plugin, knowledge);
  }

  /** The organization knowledge a session plugin carries; NONE for an unscoped plugin. */
  public static OrgKnowledge knowledgeOf(EnrollCheckPlugin plugin) {
    return plugin instanceof ScopedPlugin s ? s.knowledge : OrgKnowledge.NONE;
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

  @Override
  public String id() {
    return plugin.id();
  }

  @Override
  public RequirementSet requirements() {
    return plugin.requirements();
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
    return "ScopedPlugin[" + plugin.id() + ", " + knowledge.passages().size() + " policy passages]";
  }
}

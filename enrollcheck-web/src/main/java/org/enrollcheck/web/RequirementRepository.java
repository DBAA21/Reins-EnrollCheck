package org.enrollcheck.web;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.core.plugin.ScopedPlugin;
import org.enrollcheck.core.requirements.OrgRequirement;
import org.enrollcheck.core.requirements.Tightening;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.RequirementOverride;
import org.enrollcheck.core.store.RequirementStore;
import org.enrollcheck.core.store.ReviewSnapshot;
import org.enrollcheck.core.store.StoreUnavailableException;
import org.springframework.stereotype.Component;

/**
 * The web app's one way to an organization's requirement changes (TI-01, KL-04, KL-05): every call is scoped to one
 * organization, which callers take from the signed-in user (CurrentOrg, TI-02). Another organization's change is
 * simply not found. Also builds the plugin a stored review is shown with.
 */
@Component
public class RequirementRepository {

  private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(RequirementRepository.class);

  private final RequirementStore store;
  private final ReviewService reviews;

  public RequirementRepository(RequirementStore store, ReviewService reviews) {
    this.store = store;
    this.reviews = reviews;
  }

  public List<RequirementOverride> active(OrgId orgId, String pluginId) {
    return store.active(orgId, pluginId);
  }

  /** One change of the organization, active or not; empty for a malformed id. */
  public Optional<RequirementOverride> find(OrgId orgId, String id) {
    return KnowledgeRepository.uuid(id).flatMap(u -> store.find(orgId, u));
  }

  public RequirementStore.Saved add(RequirementStore.NewAddition addition) {
    return store.add(addition);
  }

  public RequirementStore.Saved tighten(RequirementStore.NewTightening tightening) {
    return store.tighten(tightening, this::superseded);
  }

  /** False when the organization has no such active change. */
  public boolean remove(OrgId orgId, String id, String removedBy) {
    Optional<UUID> u = KnowledgeRepository.uuid(id);
    return u.isPresent() && store.remove(orgId, u.get(), removedBy);
  }

  /**
   * The organization's policies and requirement changes for one plugin, read together before a packet is created
   * (DECISIONS "Lines S and R"). Any failure is a StoreUnavailableException: the caller answers 503 and writes nothing.
   */
  public ReviewSnapshot snapshot(OrgId orgId, String pluginId) {
    try {
      return store.snapshot(orgId, pluginId);
    } catch (StoreUnavailableException e) {
      throw e;
    } catch (RuntimeException e) {
      log.warn("Can't read the organization's knowledge and requirements: {}", e.getClass().getSimpleName());
      throw new StoreUnavailableException("the organization's knowledge and requirements could not be read", e);
    }
  }

  /**
   * Owner decision 11: an active change no longer applies when its plugin has become at least as strict, no longer
   * has the check, or is no longer installed. Such changes are retired by a new stricter value or a policy removal.
   */
  public boolean superseded(RequirementOverride o) {
    return superseded(reviews.registry(), o);
  }

  static boolean superseded(org.enrollcheck.core.plugin.PluginRegistry registry, RequirementOverride o) {
    if (o.kind() != RequirementOverride.Kind.TIGHTEN) {
      return false;
    }
    return registry.find(o.pluginId())
        .map(p -> !Tightening.effective(p.requirements(), (OrgRequirement.Tightened) o.change())).orElse(true);
  }

  /**
   * Review H2: the plugin a stored review is shown with, with the requirement changes that review ran with (its
   * snapshot, so undoing a change later doesn't alter the packet's view). Empty when the checklist is not installed.
   */
  public Optional<EnrollCheckPlugin> viewPlugin(OrgId orgId, StoredPacket s) {
    if (!s.orgId().equals(orgId.toString())) {
      return Optional.empty();
    }
    return reviews.registry().find(s.pluginId()).map(p -> ScopedPlugin.forView(p, s.orgRequirements()));
  }
}

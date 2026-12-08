package org.enrollcheck.core.store;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import org.enrollcheck.core.requirements.OrgRequirement;
import org.enrollcheck.core.requirements.OrgRequirements;

/**
 * An organization's requirement changes (KL-04, KL-05, TI-01). Every call is scoped to one organization; this is what
 * the web tier's org-scoped RequirementRepository uses. A change cites a passage of the organization's own READY
 * policy document of the same plugin; saving checks that in the same transaction that writes the change, and a policy
 * document an active change cites can't be removed ({@link PolicyStore#requestRemoval(OrgId, UUID, Predicate)}).
 */
public interface RequirementStore {

  /** At most this many active added requirements per organization and plugin (owner decision 14). */
  int MAX_ADDED = 25;

  /** A requirement to add: a document of {@code documentType} must be on file. Its id ORG-n is given on save. */
  record NewAddition(OrgId orgId, String pluginId, String description, String documentType, String policyChunkId,
      String createdBy) {}

  /** A stricter limit on one check (see {@link RequirementOverride} for the fields). */
  record NewTightening(OrgId orgId, String pluginId, String requirementId, String checkKind, String checkField,
      String pluginUnit, String unit, int checkIndex, long value, long pluginValue, String policyChunkId,
      String createdBy) {}

  /** The outcome of saving a change. */
  sealed interface Saved {
    record Done(RequirementOverride override) implements Saved {}

    /** The cited passage is not one of the organization's READY policy passages for the plugin. */
    record PassageUnusable() implements Saved {}

    /** The check already has an active stricter value that still applies. */
    record AlreadyTightened() implements Saved {}

    /** The organization already added {@link #MAX_ADDED} requirements to this plugin. */
    record TooMany() implements Saved {}
  }

  /** The organization's active changes for one plugin, oldest first. */
  List<RequirementOverride> active(OrgId orgId, String pluginId);

  /** One change of the organization, active or not. */
  Optional<RequirementOverride> find(OrgId orgId, UUID id);

  /** Adds requirement ORG-n, n one more than the highest the organization ever used for the plugin (never reused). */
  Saved add(NewAddition addition);

  /**
   * Saves a stricter value. An active value on the same check that {@code superseded} accepts (it no longer applies
   * to the current plugin) is retired in the same transaction; any other active one refuses the save.
   */
  Saved tighten(NewTightening tightening, Predicate<RequirementOverride> superseded);

  /** Undoes an active change (the row stays). False when the organization has no such active change. */
  boolean remove(OrgId orgId, UUID id, String removedBy);

  /**
   * The organization's READY policy passages and active requirement changes for one plugin, from one consistent
   * read (REPEATABLE READ on PostgreSQL): what a review of a new packet uses.
   */
  ReviewSnapshot snapshot(OrgId orgId, String pluginId);

  /** Active changes as a review applies them: added ones by number, tightened ones oldest first. */
  static OrgRequirements changes(OrgId orgId, String pluginId, List<RequirementOverride> active) {
    List<OrgRequirement> out = active.stream()
        .sorted(Comparator.comparing((RequirementOverride o) -> o.kind() == RequirementOverride.Kind.ADD ? 0 : 1)
            .thenComparingInt(o -> o.kind() == RequirementOverride.Kind.ADD
                ? OrgRequirements.number(o.requirementId()) : 0)
            .thenComparing(RequirementOverride::createdAt).thenComparing(RequirementOverride::id))
        .map(RequirementOverride::change).toList();
    return OrgRequirements.of(orgId, pluginId, out);
  }
}

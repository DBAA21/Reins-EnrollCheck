package org.enrollcheck.core.store;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.enrollcheck.core.requirements.OrgRequirement;

/**
 * One stored organization requirement change (KL-04, KL-05): an added requirement ({@link Kind#ADD}, id {@code ORG-n})
 * or a stricter limit on one check of a plugin requirement ({@link Kind#TIGHTEN}). Rows are never deleted: undoing a
 * change sets {@code removedAt} and {@code removedBy} ("superseded" when the system retired it because the plugin
 * became at least as strict, or no longer has the check). Each cites a passage of one of the organization's own
 * policy documents ({@code policyDocumentId}).
 *
 * <p>For TIGHTEN: {@code checkKind}, {@code checkField} and {@code pluginUnit} name the check; {@code value} and
 * {@code pluginValue} (the plugin's value when the change was made) are in {@code unit}, the plugin's unit except
 * years, which are counted in months. {@code checkIndex} is the check's position when the change was made.
 */
public record RequirementOverride(
    UUID id,
    OrgId orgId,
    String pluginId,
    Kind kind,
    String requirementId,
    String checkKind,
    String checkField,
    String pluginUnit,
    String unit,
    Integer checkIndex,
    Long value,
    Long pluginValue,
    String description,
    String documentType,
    UUID policyDocumentId,
    String policyChunkId,
    Instant createdAt,
    String createdBy,
    Instant removedAt,
    String removedBy) {

  public enum Kind { ADD, TIGHTEN }

  /** What {@code removedBy} says when the system retired a change that no longer applied. */
  public static final String SUPERSEDED = "superseded";

  public RequirementOverride {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(orgId, "orgId");
    Objects.requireNonNull(pluginId, "pluginId");
    Objects.requireNonNull(kind, "kind");
    Objects.requireNonNull(requirementId, "requirementId");
    Objects.requireNonNull(policyDocumentId, "policyDocumentId");
    Objects.requireNonNull(policyChunkId, "policyChunkId");
    Objects.requireNonNull(createdAt, "createdAt");
  }

  public boolean active() {
    return removedAt == null;
  }

  /** The change as a review applies it. */
  public OrgRequirement change() {
    return switch (kind) {
      case ADD -> new OrgRequirement.Added(id.toString(), requirementId, description, documentType, policyChunkId);
      case TIGHTEN -> new OrgRequirement.Tightened(id.toString(), requirementId, checkKind, checkField, pluginUnit,
          unit, value, policyChunkId);
    };
  }

  RequirementOverride removed(Instant at, String by) {
    return new RequirementOverride(id, orgId, pluginId, kind, requirementId, checkKind, checkField, pluginUnit, unit,
        checkIndex, value, pluginValue, description, documentType, policyDocumentId, policyChunkId, createdAt,
        createdBy, at, by);
  }
}

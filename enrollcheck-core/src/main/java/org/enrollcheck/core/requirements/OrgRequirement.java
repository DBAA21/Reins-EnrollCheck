package org.enrollcheck.core.requirements;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import java.util.Objects;
import org.enrollcheck.core.knowledge.PassageScope;

/**
 * One organization requirement change (KL-04, KL-05), as a review sees it: an added requirement ({@link Added}, id
 * {@code ORG-<n>}, presence only) or a stricter limit on one check of a plugin requirement ({@link Tightened}). Each
 * cites one of the organization's own policy passages. Changes only ever make a review stricter: {@link
 * RequirementMerge} applies a tightened value only while it is lower than the plugin's current one.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
    @JsonSubTypes.Type(value = OrgRequirement.Added.class, name = "ADD"),
    @JsonSubTypes.Type(value = OrgRequirement.Tightened.class, name = "TIGHTEN")})
public sealed interface OrgRequirement {

  /** The stored change's id. */
  String overrideId();

  /** {@code ORG-<n>} for an added requirement; the plugin requirement's id for a tightened check. */
  String requirementId();

  /** The organization policy passage the change cites ({@code policy:<documentId>#<n>}). */
  String policyChunkId();

  /** A requirement the organization added: a document of {@code documentType} must be on file. */
  record Added(String overrideId, String requirementId, String description, String documentType,
      String policyChunkId) implements OrgRequirement {
    public Added {
      Objects.requireNonNull(overrideId, "overrideId");
      Objects.requireNonNull(description, "description");
      Objects.requireNonNull(documentType, "documentType");
      if (!OrgRequirements.isOrgId(requirementId)) {
        throw new IllegalArgumentException("an added requirement's id is ORG-<n>: " + requirementId);
      }
      checkPolicy(policyChunkId);
    }
  }

  /**
   * A stricter limit on one check of a plugin requirement. It matches the check with this {@code checkKind}, {@code
   * field} and {@code pluginUnit} (the unit the plugin declares). {@code value} is in {@code unit}: the plugin's unit,
   * except years, which are counted in months.
   */
  record Tightened(String overrideId, String requirementId, String checkKind, String field, String pluginUnit,
      String unit, long value, String policyChunkId) implements OrgRequirement {
    public Tightened {
      Objects.requireNonNull(overrideId, "overrideId");
      Objects.requireNonNull(requirementId, "requirementId");
      Objects.requireNonNull(checkKind, "checkKind");
      Objects.requireNonNull(field, "field");
      Objects.requireNonNull(pluginUnit, "pluginUnit");
      Objects.requireNonNull(unit, "unit");
      if (OrgRequirements.isOrgId(requirementId)) {
        throw new IllegalArgumentException("only a plugin requirement can be tightened: " + requirementId);
      }
      checkPolicy(policyChunkId);
    }
  }

  private static void checkPolicy(String chunkId) {
    if (!PassageScope.isPolicy(chunkId)) {
      throw new IllegalArgumentException("a requirement change cites an organization policy passage: " + chunkId);
    }
  }
}

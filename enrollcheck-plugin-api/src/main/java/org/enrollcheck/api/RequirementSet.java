package org.enrollcheck.api;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * A plugin's display name, applicant form, document types and requirements, as declared in
 * requirements.yaml. {@code displayName} is what staff see for the domain; it defaults to the plugin id.
 * {@code applicantRole} is the word for the person who provides the documents (for example "Member"); null when the
 * plugin gives none (api 1.4).
 */
public record RequirementSet(String pluginId, String displayName, List<ApplicantField> applicantFields,
    List<DocumentTypeDef> documentTypes, List<Requirement> requirements, Map<String, SensitiveKind> sensitiveFields,
    String applicantRole) {

  public RequirementSet {
    Objects.requireNonNull(pluginId, "pluginId");
    Objects.requireNonNull(displayName, "displayName");
    applicantFields = List.copyOf(applicantFields);
    documentTypes = List.copyOf(documentTypes);
    requirements = List.copyOf(requirements);
    sensitiveFields = sensitiveFields == null ? Map.of() : Map.copyOf(sensitiveFields);
  }

  /** Without an applicant role (api 1.3 shape). */
  public RequirementSet(String pluginId, String displayName, List<ApplicantField> applicantFields,
      List<DocumentTypeDef> documentTypes, List<Requirement> requirements, Map<String, SensitiveKind> sensitiveFields) {
    this(pluginId, displayName, applicantFields, documentTypes, requirements, sensitiveFields, null);
  }

  /** Without sensitive-field marks (api 1.2 shape). */
  public RequirementSet(String pluginId, String displayName, List<ApplicantField> applicantFields,
      List<DocumentTypeDef> documentTypes, List<Requirement> requirements) {
    this(pluginId, displayName, applicantFields, documentTypes, requirements, Map.of(), null);
  }

  /** FR-29: the kind of personal data in this applicant or document field, if the plugin marked it. */
  public Optional<SensitiveKind> sensitivity(String fieldId) {
    return Optional.ofNullable(sensitiveFields.get(fieldId));
  }

  /** Without a display name or applicant form (api 1.0 shape): the display name is the plugin id. */
  public RequirementSet(String pluginId, List<DocumentTypeDef> documentTypes, List<Requirement> requirements) {
    this(pluginId, pluginId, List.of(), documentTypes, requirements, Map.of(), null);
  }

  /**
   * Parses a plugin's requirements.yaml. This is the entry point plugins use, so they depend only on
   * the spi package (SPEC section 4). Errors name the file and YAML path.
   */
  public static RequirementSet fromYaml(java.io.InputStream yaml, String fileName) {
    return new org.enrollcheck.api.internal.RequirementsLoader().load(yaml, fileName);
  }

  public Optional<Requirement> requirement(String id) {
    return requirements.stream().filter(r -> r.id().equals(id)).findFirst();
  }

  public Optional<DocumentTypeDef> documentType(String id) {
    return documentTypes.stream().filter(t -> t.id().equals(id)).findFirst();
  }
}

package org.enrollcheck.api;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A plugin's display name, applicant form, document types and requirements, as declared in
 * requirements.yaml. {@code displayName} is what staff see for the domain; it defaults to the plugin id.
 */
public record RequirementSet(String pluginId, String displayName, List<ApplicantField> applicantFields,
    List<DocumentTypeDef> documentTypes, List<Requirement> requirements) {

  public RequirementSet {
    Objects.requireNonNull(pluginId, "pluginId");
    Objects.requireNonNull(displayName, "displayName");
    applicantFields = List.copyOf(applicantFields);
    documentTypes = List.copyOf(documentTypes);
    requirements = List.copyOf(requirements);
  }

  /** Without a display name or applicant form (api 1.0 shape): the display name is the plugin id. */
  public RequirementSet(String pluginId, List<DocumentTypeDef> documentTypes, List<Requirement> requirements) {
    this(pluginId, pluginId, List.of(), documentTypes, requirements);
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

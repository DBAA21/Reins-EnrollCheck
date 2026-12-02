package org.enrollcheck.core.spi;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** A plugin's document types and requirements, as declared in requirements.yaml. */
public record RequirementSet(String pluginId, List<DocumentTypeDef> documentTypes, List<Requirement> requirements) {

  public RequirementSet {
    Objects.requireNonNull(pluginId, "pluginId");
    documentTypes = List.copyOf(documentTypes);
    requirements = List.copyOf(requirements);
  }

  /**
   * Parses a plugin's requirements.yaml. This is the entry point plugins use, so they depend only on
   * the spi package (SPEC section 4). Errors name the file and YAML path.
   */
  public static RequirementSet fromYaml(java.io.InputStream yaml, String fileName) {
    return new org.enrollcheck.core.requirements.RequirementsLoader().load(yaml, fileName);
  }

  public Optional<Requirement> requirement(String id) {
    return requirements.stream().filter(r -> r.id().equals(id)).findFirst();
  }

  public Optional<DocumentTypeDef> documentType(String id) {
    return documentTypes.stream().filter(t -> t.id().equals(id)).findFirst();
  }
}

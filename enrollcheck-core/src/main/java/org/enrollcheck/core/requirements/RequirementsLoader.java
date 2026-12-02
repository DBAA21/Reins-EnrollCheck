package org.enrollcheck.core.requirements;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.enrollcheck.core.spi.AppliesWhen;
import org.enrollcheck.core.spi.CheckSpec;
import org.enrollcheck.core.spi.DocumentTypeDef;
import org.enrollcheck.core.spi.Requirement;
import org.enrollcheck.core.spi.RequirementSet;

/**
 * Parses requirements.yaml (SPEC section 4) into a {@link RequirementSet}. All problems are collected
 * and reported together, each as {@code <file>: <yaml path>: <problem>}.
 */
public final class RequirementsLoader {

  /** Standard check kinds (FR-11). Only presence is evaluated in M1; the rest arrive in M2. */
  public static final Set<String> CHECK_KINDS = Set.of("presence", "signature", "expiry", "deadline", "consistency");

  private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

  public RequirementSet load(InputStream in, String fileName) {
    JsonNode root;
    try {
      root = YAML.readTree(in);
    } catch (IOException e) {
      throw new RequirementsException(List.of(fileName + ": not valid YAML: " + e.getMessage()));
    }
    List<String> problems = new ArrayList<>();
    if (root == null || !root.isObject()) {
      throw new RequirementsException(List.of(fileName + ": top level must be a mapping"));
    }
    String pluginId = text(root, "plugin", "plugin", fileName, problems);

    List<DocumentTypeDef> types = new ArrayList<>();
    Set<String> typeIds = new HashSet<>();
    JsonNode typesNode = root.get("documentTypes");
    if (typesNode == null || !typesNode.isArray()) {
      problems.add(fileName + ": documentTypes: must be a list");
    } else {
      for (int i = 0; i < typesNode.size(); i++) {
        String p = "documentTypes[" + i + "]";
        JsonNode t = typesNode.get(i);
        String id = text(t, "id", p + ".id", fileName, problems);
        String label = text(t, "label", p + ".label", fileName, problems);
        List<String> fields = stringList(t.get("fields"), p + ".fields", fileName, problems, false);
        if (id != null && !typeIds.add(id)) {
          problems.add(fileName + ": " + p + ".id: duplicate document type '" + id + "'");
        }
        if (id != null && label != null) {
          types.add(new DocumentTypeDef(id, label, fields));
        }
      }
    }

    List<Requirement> requirements = new ArrayList<>();
    Set<String> reqIds = new HashSet<>();
    JsonNode reqsNode = root.get("requirements");
    if (reqsNode == null || !reqsNode.isArray()) {
      problems.add(fileName + ": requirements: must be a list");
    } else {
      for (int i = 0; i < reqsNode.size(); i++) {
        Requirement r = requirement(reqsNode.get(i), "requirements[" + i + "]", fileName, typeIds, problems);
        if (r != null) {
          if (!reqIds.add(r.id())) {
            problems.add(fileName + ": requirements[" + i + "].id: duplicate requirement '" + r.id() + "'");
          }
          requirements.add(r);
        }
      }
    }

    if (!problems.isEmpty()) {
      throw new RequirementsException(problems);
    }
    return new RequirementSet(pluginId, types, requirements);
  }

  private static Requirement requirement(JsonNode n, String p, String file, Set<String> typeIds, List<String> problems) {
    if (n == null || !n.isObject()) {
      problems.add(file + ": " + p + ": must be a mapping");
      return null;
    }
    int before = problems.size();
    String id = text(n, "id", p + ".id", file, problems);
    String description = text(n, "description", p + ".description", file, problems);
    String docType = text(n, "documentType", p + ".documentType", file, problems);
    if (docType != null && !typeIds.contains(docType)) {
      problems.add(file + ": " + p + ".documentType: unknown document type '" + docType + "'");
    }
    AppliesWhen applies = appliesWhen(n.get("appliesWhen"), p + ".appliesWhen", file, problems);
    List<CheckSpec> checks = checks(n.get("checks"), p + ".checks", file, problems);
    List<String> citations = stringList(n.get("citations"), p + ".citations", file, problems, true);
    if (problems.size() > before) {
      return null;
    }
    return new Requirement(id, description, docType, applies, checks, citations);
  }

  private static AppliesWhen appliesWhen(JsonNode n, String p, String file, List<String> problems) {
    if (n == null || n.isNull() || (n.isTextual() && n.asText().equals("always"))) {
      return new AppliesWhen.Always();
    }
    if (n.isObject() && n.has("attribute") && n.has("equals") && n.size() == 2
        && n.get("attribute").isTextual() && n.get("equals").isValueNode()) {
      return new AppliesWhen.AttributeEquals(n.get("attribute").asText(), n.get("equals").asText());
    }
    problems.add(file + ": " + p + ": must be 'always' or { attribute: <name>, equals: <value> }");
    return new AppliesWhen.Always();
  }

  private static List<CheckSpec> checks(JsonNode n, String p, String file, List<String> problems) {
    List<CheckSpec> out = new ArrayList<>();
    if (n == null || !n.isArray() || n.isEmpty()) {
      problems.add(file + ": " + p + ": must be a non-empty list");
      return out;
    }
    for (int i = 0; i < n.size(); i++) {
      JsonNode c = n.get(i);
      String cp = p + "[" + i + "]";
      String kind;
      Map<String, Object> params = new LinkedHashMap<>();
      if (c.isTextual()) {
        kind = c.asText();
      } else if (c.isObject() && c.size() == 1) {
        var entry = c.fields().next();
        kind = entry.getKey();
        if (!entry.getValue().isObject()) {
          problems.add(file + ": " + cp + "." + kind + ": parameters must be a mapping");
          continue;
        }
        entry.getValue().fields().forEachRemaining(e -> params.put(e.getKey(), scalar(e.getValue())));
      } else {
        problems.add(file + ": " + cp + ": must be a check name or { <check>: { ... } }");
        continue;
      }
      if (!CHECK_KINDS.contains(kind)) {
        problems.add(file + ": " + cp + ": unknown check kind '" + kind + "'");
        continue;
      }
      out.add(new CheckSpec(kind, params));
    }
    return out;
  }

  private static Object scalar(JsonNode v) {
    if (v.isInt() || v.isLong()) {
      return v.asLong();
    }
    if (v.isNumber()) {
      return v.asDouble();
    }
    if (v.isBoolean()) {
      return v.asBoolean();
    }
    return v.asText();
  }

  private static String text(JsonNode n, String field, String p, String file, List<String> problems) {
    JsonNode v = n == null ? null : n.get(field);
    if (v == null || !v.isTextual() || v.asText().isBlank()) {
      problems.add(file + ": " + p + ": required, must be a non-empty string");
      return null;
    }
    return v.asText();
  }

  private static List<String> stringList(JsonNode n, String p, String file, List<String> problems, boolean nonEmpty) {
    List<String> out = new ArrayList<>();
    if (n == null || !n.isArray()) {
      problems.add(file + ": " + p + ": must be a list");
      return out;
    }
    for (int i = 0; i < n.size(); i++) {
      if (!n.get(i).isTextual()) {
        problems.add(file + ": " + p + "[" + i + "]: must be a string");
      } else {
        out.add(n.get(i).asText());
      }
    }
    if (nonEmpty && out.isEmpty()) {
      problems.add(file + ": " + p + ": must not be empty");
    }
    return out;
  }
}

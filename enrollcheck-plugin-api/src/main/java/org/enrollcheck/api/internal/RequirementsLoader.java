package org.enrollcheck.api.internal;

import org.enrollcheck.api.RequirementsException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.enrollcheck.api.ApplicantField;
import org.enrollcheck.api.AppliesWhen;
import org.enrollcheck.api.CheckSpec;
import org.enrollcheck.api.DocumentTypeDef;
import org.enrollcheck.api.Requirement;
import org.enrollcheck.api.RequirementSet;
import org.enrollcheck.api.SensitiveKind;

/**
 * Parses requirements.yaml (SPEC section 4) into a {@link RequirementSet}. All problems are collected
 * and reported together, each as {@code <file>: <yaml path>: <problem>}.
 */
public final class RequirementsLoader {

  /** Standard check kinds (FR-11). Their parameters are checked by {@link #checkParams}. */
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
    String displayName = pluginId;
    if (root.has("displayName")) {
      displayName = text(root, "displayName", "displayName", fileName, problems);
    }
    // Optional (api 1.4): the word for the person who provides the documents.
    String applicantRole = root.has("applicantRole")
        ? text(root, "applicantRole", "applicantRole", fileName, problems) : null;
    List<ApplicantField> applicantFields = applicantFields(root.get("applicantFields"), fileName, problems);

    List<DocumentTypeDef> types = new ArrayList<>();
    Set<String> typeIds = new HashSet<>();
    Map<String, List<String>> typeFields = new LinkedHashMap<>();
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
          typeFields.put(id, fields);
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
        Requirement r = requirement(reqsNode.get(i), "requirements[" + i + "]", fileName, typeFields, problems);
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
    Map<String, SensitiveKind> sensitive = sensitiveFields(root.get("sensitiveFields"), applicantFields, typeFields,
        fileName, problems);
    if (!problems.isEmpty()) {
      throw new RequirementsException(problems);
    }
    return new RequirementSet(pluginId, displayName, applicantFields, types, requirements, sensitive, applicantRole);
  }

  /**
   * Optional: {@code sensitiveFields: { <field id>: ssn | dob | health }}, for applicant-form fields and document
   * fields (FR-29). An id that is neither is an error, so a typo can't leave a value unmasked.
   */
  private static Map<String, SensitiveKind> sensitiveFields(JsonNode n, List<ApplicantField> applicant,
      Map<String, List<String>> typeFields, String file, List<String> problems) {
    Map<String, SensitiveKind> out = new LinkedHashMap<>();
    if (n == null) {
      return out;
    }
    if (!n.isObject()) {
      problems.add(file + ": sensitiveFields: must be a mapping of field id to ssn, dob or health");
      return out;
    }
    Set<String> known = new HashSet<>();
    applicant.forEach(f -> known.add(f.id()));
    typeFields.values().forEach(known::addAll);
    n.fields().forEachRemaining(e -> {
      String p = "sensitiveFields." + e.getKey();
      if (!known.contains(e.getKey())) {
        problems.add(file + ": " + p + ": not an applicant field or a document field");
      }
      SensitiveKind kind = null;
      if (e.getValue().isTextual()) {
        try {
          kind = SensitiveKind.valueOf(e.getValue().asText().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
          // reported below
        }
      }
      if (kind == null) {
        problems.add(file + ": " + p + ": must be ssn, dob or health");
      } else {
        out.put(e.getKey(), kind);
      }
    });
    return out;
  }

  /** Optional; each field has an id, a label, a type, and options exactly when it is a choice. */
  private static List<ApplicantField> applicantFields(JsonNode n, String file, List<String> problems) {
    List<ApplicantField> out = new ArrayList<>();
    if (n == null) {
      return out;
    }
    if (!n.isArray()) {
      problems.add(file + ": applicantFields: must be a list");
      return out;
    }
    Set<String> ids = new HashSet<>();
    for (int i = 0; i < n.size(); i++) {
      String p = "applicantFields[" + i + "]";
      JsonNode f = n.get(i);
      String id = text(f, "id", p + ".id", file, problems);
      String label = text(f, "label", p + ".label", file, problems);
      String typeName = text(f, "type", p + ".type", file, problems);
      ApplicantField.Type type = null;
      if (typeName != null) {
        try {
          type = ApplicantField.Type.valueOf(typeName.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
          problems.add(file + ": " + p + ".type: must be one of text, date, choice, email");
        }
      }
      boolean required = false;
      JsonNode req = f == null ? null : f.get("required");
      if (req != null && !req.isBoolean()) {
        problems.add(file + ": " + p + ".required: must be true or false");
      } else if (req != null) {
        required = req.asBoolean();
      }
      List<String> options = f != null && f.has("options")
          ? stringList(f.get("options"), p + ".options", file, problems, false) : List.of();
      boolean optionsGiven = f != null && f.has("options") && f.get("options").isArray() && f.get("options").size() > 0;
      if (optionsGiven && options.size() < f.get("options").size()) {
        type = null; // the invalid entries are already reported
      } else if (type != null && (type == ApplicantField.Type.CHOICE) == options.isEmpty()) {
        problems.add(file + ": " + p + ".options: " + (options.isEmpty()
            ? "a choice needs a non-empty list of options" : "only a choice has options"));
        type = null;
      }
      if (id != null && !ids.add(id)) {
        problems.add(file + ": " + p + ".id: duplicate applicant field '" + id + "'");
      }
      if (id != null && label != null && type != null) {
        out.add(new ApplicantField(id, label, type, required, options));
      }
    }
    return out;
  }

  private static Requirement requirement(
      JsonNode n, String p, String file, Map<String, List<String>> typeFields, List<String> problems) {
    if (n == null || !n.isObject()) {
      problems.add(file + ": " + p + ": must be a mapping");
      return null;
    }
    int before = problems.size();
    String id = text(n, "id", p + ".id", file, problems);
    String description = text(n, "description", p + ".description", file, problems);
    String docType = text(n, "documentType", p + ".documentType", file, problems);
    if (docType != null && !typeFields.containsKey(docType)) {
      problems.add(file + ": " + p + ".documentType: unknown document type '" + docType + "'");
    }
    AppliesWhen applies = appliesWhen(n.get("appliesWhen"), p + ".appliesWhen", file, problems);
    List<CheckSpec> checks = checks(n.get("checks"), p + ".checks", file, problems);
    for (int i = 0; i < checks.size(); i++) {
      checkParams(checks.get(i), docType, typeFields, p + ".checks[" + i + "]." + checks.get(i).kind(), file, problems);
    }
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
        entry.getValue().fields().forEachRemaining(e -> params.put(e.getKey(), value(e.getValue())));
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

  /**
   * Each check kind's parameters (SPEC section 4). A field a check reads must be one of the document
   * type's fields; consistency fields must belong to at least one type.
   */
  private static void checkParams(
      CheckSpec c, String docType, Map<String, List<String>> typeFields, String p, String file, List<String> problems) {
    Map<String, Object> params = c.params();
    List<String> own = docType == null ? List.of() : typeFields.getOrDefault(docType, List.of());
    switch (c.kind()) {
      case "presence" -> {
        allowOnly(params, Set.of("anyOf"), p, file, problems);
        if (params.containsKey("anyOf")) {
          List<String> types = stringList(params.get("anyOf"), p + ".anyOf", file, problems);
          if (types != null) {
            types.stream().filter(t -> !typeFields.containsKey(t))
                .forEach(t -> problems.add(file + ": " + p + ".anyOf: unknown document type '" + t + "'"));
            if (docType != null && !types.contains(docType)) {
              problems.add(file + ": " + p + ".anyOf: must include the requirement's document type '" + docType + "'");
            }
          }
        }
      }
      case "signature" -> {
        allowOnly(params, Set.of("field"), p, file, problems);
        fieldOf(params, "field", own, docType, p, file, problems);
      }
      case "expiry" -> {
        allowOnly(params, Set.of("field", "validFor", "unit"), p, file, problems);
        fieldOf(params, "field", own, docType, p, file, problems);
        number(params, "validFor", 1, p, file, problems);
        oneOf(params, "unit", Set.of("days", "months", "years"), p, file, problems);
      }
      case "deadline" -> {
        allowOnly(params, Set.of("field", "within", "unit", "after"), p, file, problems);
        fieldOf(params, "field", own, docType, p, file, problems);
        number(params, "within", 0, p, file, problems);
        oneOf(params, "unit", Set.of("days", "businessDays"), p, file, problems);
        if (!(params.get("after") instanceof String s) || s.isBlank()) {
          problems.add(file + ": " + p + ".after: required, an applicant attribute or a field of " + docType);
        }
      }
      case "consistency" -> {
        allowOnly(params, Set.of("fields"), p, file, problems);
        List<String> fields = params.containsKey("fields")
            ? stringList(params.get("fields"), p + ".fields", file, problems) : null;
        if (fields == null || fields.isEmpty()) {
          problems.add(file + ": " + p + ".fields: required, a non-empty list of field names");
        } else {
          fields.stream().filter(f -> typeFields.values().stream().noneMatch(l -> l.contains(f)))
              .forEach(f -> problems.add(file + ": " + p + ".fields: no document type has a field '" + f + "'"));
        }
      }
      default -> { }
    }
  }

  private static void allowOnly(Map<String, Object> params, Set<String> allowed, String p, String file, List<String> problems) {
    params.keySet().stream().filter(k -> !allowed.contains(k)).sorted()
        .forEach(k -> problems.add(file + ": " + p + "." + k + ": unknown parameter (allowed: "
            + String.join(", ", new java.util.TreeSet<>(allowed)) + ")"));
  }

  private static void fieldOf(
      Map<String, Object> params, String key, List<String> own, String docType, String p, String file, List<String> problems) {
    Object v = params.get(key);
    if (!(v instanceof String s) || s.isBlank()) {
      problems.add(file + ": " + p + "." + key + ": required, a field name");
    } else if (docType != null && !own.contains(s)) {
      problems.add(file + ": " + p + "." + key + ": '" + s + "' is not a field of document type '" + docType + "'");
    }
  }

  private static void number(Map<String, Object> params, String key, long min, String p, String file, List<String> problems) {
    if (!(params.get(key) instanceof Long n) || n < min) {
      problems.add(file + ": " + p + "." + key + ": required, a whole number >= " + min);
    }
  }

  private static void oneOf(
      Map<String, Object> params, String key, Set<String> allowed, String p, String file, List<String> problems) {
    if (!(params.get(key) instanceof String s) || !allowed.contains(s)) {
      problems.add(file + ": " + p + "." + key + ": must be one of " + new java.util.TreeSet<>(allowed));
    }
  }

  @SuppressWarnings("unchecked")
  private static List<String> stringList(Object v, String p, String file, List<String> problems) {
    if (v instanceof List<?> list) {
      return (List<String>) list;
    }
    problems.add(file + ": " + p + ": must be a list of strings");
    return null;
  }

  /** A scalar, or a list of strings (for anyOf and fields). */
  private static Object value(JsonNode v) {
    if (v.isArray()) {
      List<String> out = new ArrayList<>();
      v.forEach(x -> out.add(x.isTextual() ? x.asText() : null));
      return out.contains(null) ? v.toString() : out;
    }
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
        problems.add(file + ": " + p + "[" + i + "]: must be a string"
            + (n.get(i).isBoolean() ? " (YAML reads yes, no, on, off, true and false as booleans: quote them)" : ""));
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

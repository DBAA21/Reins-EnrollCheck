package org.enrollcheck.core.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Validates JSON against a JSON Schema (draft 2020-12). Used for tool inputs (FR-09) and report.json (FR-22). */
public final class SchemaValidator {

  private static final JsonSchemaFactory FACTORY = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
  private static final Map<JsonNode, JsonSchema> CACHE = new ConcurrentHashMap<>();

  private SchemaValidator() {}

  /** An empty list means the instance is valid. Messages name the JSON path of each problem. */
  public static List<String> validate(JsonNode schema, JsonNode instance) {
    JsonSchema compiled = CACHE.computeIfAbsent(schema, FACTORY::getSchema);
    return compiled.validate(instance).stream().map(ValidationMessage::getMessage).sorted().toList();
  }
}

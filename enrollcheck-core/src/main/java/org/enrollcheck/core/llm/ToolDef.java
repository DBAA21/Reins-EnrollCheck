package org.enrollcheck.core.llm;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Objects;

/** A tool the model may call. {@code inputSchema} is a JSON Schema object. */
public record ToolDef(String name, String description, JsonNode inputSchema) {
  public ToolDef {
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(description, "description");
    Objects.requireNonNull(inputSchema, "inputSchema");
  }
}

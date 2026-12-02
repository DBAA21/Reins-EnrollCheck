package org.enrollcheck.core.llm;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Objects;

/** A provider-neutral piece of model output: text, or a tool call. */
public sealed interface ContentBlock {

  record Text(String text) implements ContentBlock {
    public Text {
      Objects.requireNonNull(text, "text");
    }
  }

  record ToolUse(String id, String name, JsonNode input) implements ContentBlock {
    public ToolUse {
      Objects.requireNonNull(id, "id");
      Objects.requireNonNull(name, "name");
      Objects.requireNonNull(input, "input");
    }
  }
}

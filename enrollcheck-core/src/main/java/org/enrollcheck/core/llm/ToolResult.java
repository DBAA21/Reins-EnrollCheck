package org.enrollcheck.core.llm;

import java.util.Objects;

/** The answer to one tool call. {@code isError} tells the model its input was rejected. */
public record ToolResult(String toolUseId, String content, boolean isError) {
  public ToolResult {
    Objects.requireNonNull(toolUseId, "toolUseId");
    Objects.requireNonNull(content, "content");
  }
}

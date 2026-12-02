package org.enrollcheck.core.llm;

import java.util.List;
import java.util.Objects;

/** One call to the model. The model id and effort come from the client's configuration. */
public record LlmRequest(Purpose purpose, String system, List<LlmMessage> messages, List<ToolDef> tools, int maxTokens) {
  public LlmRequest {
    Objects.requireNonNull(purpose, "purpose");
    Objects.requireNonNull(system, "system");
    messages = List.copyOf(messages);
    tools = List.copyOf(tools);
    if (messages.isEmpty()) {
      throw new IllegalArgumentException("a request needs at least one message");
    }
  }
}

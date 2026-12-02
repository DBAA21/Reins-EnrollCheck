package org.enrollcheck.core.llm;

import java.util.List;
import java.util.Objects;

/** One turn in a conversation. */
public sealed interface LlmMessage {

  /** A user turn: text plus, after a tool call, the tool results. */
  record User(String text, List<ToolResult> toolResults) implements LlmMessage {
    public User {
      toolResults = List.copyOf(toolResults);
      if ((text == null || text.isBlank()) && toolResults.isEmpty()) {
        throw new IllegalArgumentException("a user turn needs text or tool results");
      }
    }

    public static User text(String text) {
      return new User(text, List.of());
    }
  }

  /**
   * An assistant turn, echoed back during a tool loop. {@code providerPayload} is the client's own,
   * immutable representation of the full response (thinking blocks included), so it can be sent back
   * unchanged. It is null for turns the client didn't produce.
   */
  record Assistant(List<ContentBlock> content, Object providerPayload) implements LlmMessage {
    public Assistant {
      content = List.copyOf(Objects.requireNonNull(content, "content"));
    }
  }
}

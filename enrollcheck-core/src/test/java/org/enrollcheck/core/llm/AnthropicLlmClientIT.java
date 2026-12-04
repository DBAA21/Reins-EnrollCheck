package org.enrollcheck.core.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * One real call to the Claude API with a tool (M1 done-criterion). Costs a fraction of a cent. Runs
 * only under {@code mvn -q verify -Pintegration}, and is skipped when ANTHROPIC_API_KEY or ENROLLCHECK_LLM_MODEL is
 * unset.
 */
@Tag("integration")
class AnthropicLlmClientIT {

  @Test
  void realCallUsesTheToolAndReportsUsage() throws Exception {
    assumeTrue(System.getenv("ANTHROPIC_API_KEY") != null && !System.getenv("ANTHROPIC_API_KEY").isBlank(),
        "ANTHROPIC_API_KEY is not set");
    // D18: no pinned model; the platform default comes from the environment.
    String model = System.getenv("ENROLLCHECK_LLM_MODEL");
    assumeTrue(model != null && !model.isBlank(), "ENROLLCHECK_LLM_MODEL is not set");
    var connection = new ModelConnection("anthropic", model, "low", java.util.Map.of(),
        new ModelConnection.Capabilities(true, true, java.util.Set.of()));
    var client = new RetryingLlmClient(
        AnthropicLlmClient.fromEnv(connection, Duration.ofSeconds(120)), 3, Duration.ofSeconds(1));
    var schema = Json.mapper().readTree("""
        { "type": "object", "additionalProperties": false, "required": ["answer"],
          "properties": { "answer": { "type": "string" } } }""");
    var tool = new ToolDef("record_answer", "Record the answer.", schema);
    var request = new LlmRequest(Purpose.REVIEWER_EXTRACT,
        "You are a test harness. Always answer by calling the record_answer tool.",
        List.of(LlmMessage.User.text("Call record_answer with the answer \"ok\".")), List.of(tool), 2000);

    var response = client.complete(request).toCompletableFuture().get(3, TimeUnit.MINUTES);

    System.out.printf("served model=%s stop=%s in=%d out=%d%n",
        response.model(), response.stopReason(), response.inputTokens(), response.outputTokens());
    assertThat(response.model()).startsWith(model);
    assertThat(response.inputTokens()).isPositive();
    assertThat(response.stopReason()).isEqualTo(StopReason.TOOL_USE);
    assertThat(response.toolUses()).singleElement().satisfies(u -> {
      assertThat(u.name()).isEqualTo("record_answer");
      assertThat(SchemaValidator.validate(schema, u.input())).isEmpty();
    });

    // Second turn of a tool loop: the assistant turn goes back unchanged (thinking blocks included)
    // with the tool result, as the Reviewer does.
    var use = response.toolUses().get(0);
    var followUp = new LlmRequest(Purpose.REVIEWER_EXTRACT, request.system(), List.of(
        request.messages().get(0), response.asAssistantTurn(),
        new LlmMessage.User("Thanks. Reply with the single word done.", List.of(new ToolResult(use.id(), "recorded", false)))),
        List.of(tool), 2000);
    var second = client.complete(followUp).toCompletableFuture().get(3, TimeUnit.MINUTES);
    System.out.printf("second turn stop=%s in=%d out=%d%n", second.stopReason(), second.inputTokens(), second.outputTokens());
    assertThat(second.stopReason()).isIn(StopReason.END_TURN, StopReason.TOOL_USE);
  }
}

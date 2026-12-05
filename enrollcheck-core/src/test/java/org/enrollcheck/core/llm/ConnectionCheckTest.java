package org.enrollcheck.core.llm;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;
import java.util.Set;
import org.enrollcheck.core.testkit.FakeLlmClient;
import org.junit.jupiter.api.Test;

/** LM-06: a connection can be saved only when the model calls a tool with schema-valid input. */
class ConnectionCheckTest {

  private static final ModelConnection CONNECTION = new ModelConnection(ModelConnection.OPENAI_COMPATIBLE, "m", null,
      Map.of(), new ModelConnection.Capabilities(false, false, Set.of()), "https://models.example.org/v1");
  private static final Duration TIMEOUT = Duration.ofSeconds(2);

  @Test
  void aModelThatCallsTheToolWithValidInputPasses() {
    var r = ConnectionCheck.run(CONNECTION, c -> new FakeLlmClient().otherwise(req -> FakeLlmClient.tools(
        FakeLlmClient.toolUse(ConnectionCheck.TOOL, "{\"answer\":\"ok\",\"number\":7}"))), TIMEOUT);
    assertThat(r.ok()).isTrue();
    assertThat(r.problems()).isEmpty();
    assertThat(r.capabilities().toolCalling()).isTrue();
    assertThat(r.capabilities().jsonSchemaOutput()).isTrue();
    assertThat(r.capabilities().acceptedSampling()).containsExactly("temperature");
  }

  @Test
  void aModelWithoutToolCallingCannotBeSaved() {
    var r = ConnectionCheck.run(CONNECTION, c -> new FakeLlmClient().otherwise(req -> FakeLlmClient.endTurn(
        "{\"answer\":\"ok\",\"number\":7}")), TIMEOUT);
    assertThat(r.ok()).isFalse();
    assertThat(r.problems()).containsExactly(ConnectionCheck.NO_TOOL_CALL);
    assertThat(r.capabilities().toolCalling()).isFalse();
  }

  @Test
  void toolInputThatBreaksTheSchemaCannotBeSaved() {
    var r = ConnectionCheck.run(CONNECTION, c -> new FakeLlmClient().otherwise(req -> FakeLlmClient.tools(
        FakeLlmClient.toolUse(ConnectionCheck.TOOL, "{\"answer\":\"yes\"}"))), TIMEOUT);
    assertThat(r.ok()).isFalse();
    assertThat(r.problems()).containsExactly(ConnectionCheck.BAD_JSON);
    assertThat(r.capabilities().toolCalling()).isTrue();
    assertThat(r.capabilities().jsonSchemaOutput()).isFalse();
  }

  @Test
  void aModelThatRejectsSamplingStillPassesButIsMarked() {
    var r = ConnectionCheck.run(CONNECTION, c -> c.sentSampling().isEmpty()
        ? new FakeLlmClient().otherwise(req -> FakeLlmClient.tools(
            FakeLlmClient.toolUse(ConnectionCheck.TOOL, "{\"answer\":\"ok\",\"number\":7}")))
        : new FakeLlmClient().thenFail(LlmCallException.Kind.INVALID_REQUEST), TIMEOUT);
    assertThat(r.ok()).isTrue();
    assertThat(r.capabilities().acceptedSampling()).isEmpty();
  }

  @Test
  void anUnreachableModelFailsWithAPlainReason() {
    var r = ConnectionCheck.run(CONNECTION, c -> new FakeLlmClient().thenFail(LlmCallException.Kind.SERVER), TIMEOUT);
    assertThat(r.ok()).isFalse();
    assertThat(r.problems()).singleElement().satisfies(p -> assertThat(p).startsWith("The model could not be reached"));
  }

  @Test
  void aModelThatNeverAnswersTimesOut() {
    var r = ConnectionCheck.run(CONNECTION, c -> new FakeLlmClient().thenHang(), Duration.ofMillis(200));
    assertThat(r.ok()).isFalse();
    assertThat(r.problems()).singleElement().satisfies(p -> assertThat(p).contains("no answer within"));
  }
}

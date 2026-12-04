package org.enrollcheck.core.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.typesafe.config.ConfigFactory;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.enrollcheck.core.config.EnrollCheckSettings;
import org.junit.jupiter.api.Test;

/** D18, LM-02, LM-05: no pinned model, and sampling settings go only to models that accept them. No network. */
class ModelConnectionTest {

  private static final LlmRequest REQUEST = new LlmRequest(Purpose.REVIEWER_EXTRACT, "system",
      List.of(LlmMessage.User.text("hello")), List.of(), 100);

  /** A client that is never called: only the parameters it would send are inspected. */
  private static AnthropicLlmClient client(ModelConnection c) {
    var sdk = AnthropicOkHttpClient.builder().apiKey("not-used").build().async();
    return new AnthropicLlmClient(sdk, c);
  }

  private static ModelConnection connection(Map<String, Double> wanted, Set<String> accepted) {
    return new ModelConnection("anthropic", "model-under-test", null, wanted,
        new ModelConnection.Capabilities(true, true, accepted));
  }

  @Test
  void aModelThatRejectsSamplingParametersNeverReceivesOne() {
    var c = connection(Map.of("temperature", 0.0, "top_p", 0.9, "top_k", 5.0), Set.of());

    var params = client(c).toParams(REQUEST);

    assertThat(params._additionalBodyProperties()).doesNotContainKeys("temperature", "top_p", "top_k");
    assertThat(c.sentSettings()).containsOnlyKeys("provider", "model");
  }

  @Test
  void aModelThatAcceptsTemperatureGetsOnlyThat() {
    var c = connection(Map.of("temperature", 0.0, "top_p", 0.9), Set.of("temperature"));

    var params = client(c).toParams(REQUEST);

    assertThat(params._additionalBodyProperties()).containsOnlyKeys("temperature");
    assertThat(params._additionalBodyProperties().get("temperature").asNumber()).contains(0.0);
    assertThat(params.model().asString()).isEqualTo("model-under-test");
    assertThat(c.sentSettings()).containsExactly(Map.entry("provider", "anthropic"),
        Map.entry("model", "model-under-test"), Map.entry("temperature", 0.0));
  }

  @Test
  void unknownSamplingSettingsAreRefused() {
    assertThatThrownBy(() -> connection(Map.of("seed", 1.0), Set.of()))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("seed");
    assertThatThrownBy(() -> new ModelConnection.Capabilities(true, true, Set.of("seed")))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void theRepositoryPinsNoModel() {
    var settings = EnrollCheckSettings.from(ConfigFactory.parseString("").withFallback(
        ConfigFactory.defaultReference()).resolve());
    // The default provider is set (LM-02); the model id comes only from ENROLLCHECK_LLM_MODEL.
    assertThat(settings.defaultConnection().provider()).isEqualTo("anthropic");
    if (System.getenv("ENROLLCHECK_LLM_MODEL") == null) {
      assertThat(settings.model()).isEmpty();
      assertThat(settings.defaultConnection().capabilities().acceptedSampling()).isEmpty();
      assertThatThrownBy(() -> LlmClients.create(settings.defaultConnection(), Duration.ofSeconds(1)))
          .isInstanceOf(IllegalStateException.class).hasMessageContaining("ENROLLCHECK_LLM_MODEL");
    }
  }

  @Test
  void settingsFillTheConnectionAndTheJudgeFallsBackToTheSameModel() {
    var settings = EnrollCheckSettings.from(ConfigFactory.parseString("""
        enrollcheck.llm { model = "m-1", accepted-sampling = "temperature, top_k", temperature = "0", top-k = "4" }
        """).withFallback(ConfigFactory.defaultReference()).resolve());
    var c = settings.defaultConnection();
    assertThat(c.modelId()).isEqualTo("m-1");
    assertThat(c.sentSampling()).containsExactly(Map.entry("temperature", 0.0), Map.entry("top_k", 4.0));
    assertThat(settings.judgeConnection().modelId()).isEqualTo(
        System.getenv("ENROLLCHECK_JUDGE_MODEL") == null ? "m-1" : System.getenv("ENROLLCHECK_JUDGE_MODEL"));
  }

  @Test
  void aProviderWithoutAnAdapterFailsPlainly() {
    var c = new ModelConnection("openai-compatible", "m", null, Map.of(),
        new ModelConnection.Capabilities(true, true, Set.of()));
    assertThatThrownBy(() -> LlmClients.create(c, Duration.ofSeconds(1)))
        .isInstanceOf(IllegalStateException.class).hasMessageContaining("openai-compatible");
  }
}

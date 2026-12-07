package org.enrollcheck.core.llm;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * One model a review talks to (requirements LM-02, LM-05; DECISIONS D18): which provider and model, the settings to
 * send, and what the model accepts. Nothing pins a model: the platform default comes from environment variables, and
 * later an organization can bring its own connection (LM-03).
 *
 * @param provider the adapter that serves it, such as {@code anthropic}
 * @param modelId the provider's model id; blank when nothing is configured
 * @param effort the provider's effort setting, or null to send none
 * @param sampling sampling settings wanted ({@code temperature}, {@code top_p}, {@code top_k}); only those the model
 *     accepts are sent
 * @param capabilities what the model supports
 * @param baseUrl where the provider's API is, or null for the provider's own default (the platform default model;
 *     an organization's OpenAI-compatible server always names one, LM-03, LM-08)
 */
public record ModelConnection(String provider, String modelId, String effort, Map<String, Double> sampling,
    Capabilities capabilities, String baseUrl) {

  /** The providers with an adapter (LM-04). */
  public static final String ANTHROPIC = "anthropic";
  public static final String OPENAI_COMPATIBLE = "openai-compatible";

  public ModelConnection(String provider, String modelId, String effort, Map<String, Double> sampling,
      Capabilities capabilities) {
    this(provider, modelId, effort, sampling, capabilities, null);
  }

  /** The sampling settings an adapter knows how to send. */
  public static final Set<String> SAMPLING_SETTINGS = Set.of("temperature", "top_p", "top_k");

  /**
   * What a model supports (LM-05).
   *
   * @param acceptedSampling the sampling settings it accepts; empty for a model that rejects them all
   */
  public record Capabilities(boolean toolCalling, boolean jsonSchemaOutput, Set<String> acceptedSampling) {
    public Capabilities {
      acceptedSampling = Set.copyOf(acceptedSampling);
      for (String s : acceptedSampling) {
        if (!SAMPLING_SETTINGS.contains(s)) {
          throw new IllegalArgumentException("unknown sampling setting: " + s + " (known: " + SAMPLING_SETTINGS + ")");
        }
      }
    }
  }

  public ModelConnection {
    Objects.requireNonNull(provider, "provider");
    modelId = modelId == null ? "" : modelId.strip();
    effort = effort == null || effort.isBlank() ? null : effort.strip();
    sampling = Map.copyOf(sampling == null ? Map.of() : sampling);
    for (String s : sampling.keySet()) {
      if (!SAMPLING_SETTINGS.contains(s)) {
        throw new IllegalArgumentException("unknown sampling setting: " + s + " (known: " + SAMPLING_SETTINGS + ")");
      }
    }
    Objects.requireNonNull(capabilities, "capabilities");
    baseUrl = baseUrl == null || baseUrl.isBlank() ? null : baseUrl.strip();
  }

  /** The same connection with another model, such as a separate Judge model. */
  public ModelConnection withModel(String otherModelId) {
    return new ModelConnection(provider, otherModelId, effort, sampling, capabilities, baseUrl);
  }

  /** The sampling settings that are actually sent: the wanted ones the model accepts (LM-05). */
  public Map<String, Double> sentSampling() {
    Map<String, Double> out = new LinkedHashMap<>();
    sampling.entrySet().stream().filter(e -> capabilities.acceptedSampling().contains(e.getKey()))
        .sorted(Map.Entry.comparingByKey()).forEach(e -> out.put(e.getKey(), e.getValue()));
    return out;
  }

  /** Provider, model and every setting actually sent, for the audit log and eval output (NFR-07). */
  public Map<String, Object> sentSettings() {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("provider", provider);
    out.put("model", modelId);
    if (effort != null) {
      out.put("effort", effort);
    }
    out.putAll(sentSampling());
    return out;
  }
}

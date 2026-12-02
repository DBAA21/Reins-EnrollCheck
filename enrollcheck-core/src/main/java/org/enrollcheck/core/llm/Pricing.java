package org.enrollcheck.core.llm;

/** Dollars per million tokens, from config (DECISIONS: model pricing). */
public record Pricing(double inputPerMTok, double outputPerMTok, double cacheReadPerMTok) {

  public double cost(LlmResponse r) {
    return (r.inputTokens() * inputPerMTok + r.outputTokens() * outputPerMTok + r.cacheReadTokens() * cacheReadPerMTok) / 1_000_000.0;
  }
}

package org.enrollcheck.web;

import com.typesafe.config.ConfigFactory;
import org.enrollcheck.core.config.EnrollCheckSettings;
import org.enrollcheck.core.llm.EndpointPolicy;
import org.enrollcheck.core.llm.LlmClients;
import org.enrollcheck.core.llm.ModelResolver;
import org.enrollcheck.core.llm.RetryingLlmClient;
import org.enrollcheck.core.secrets.EncryptionService;
import org.enrollcheck.core.store.ModelConnectionStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Organizations' own model connections (LM-03..LM-09): where they may point (LM-08, with the platform-approved
 * private hosts from {@code ENROLLCHECK_PRIVATE_MODEL_HOSTS}), how their clients are built, and which one a review
 * uses. The platform default model (LM-02) stays in ReviewService.
 */
@Configuration
public class ModelConfig {

  /** The review settings (timeouts, retries), read the same way ReviewService reads them. */
  @Bean
  EnrollCheckSettings modelSettings() {
    return EnrollCheckSettings.from(ConfigFactory.load());
  }

  @Bean
  EndpointPolicy endpointPolicy(@Value("${" + EndpointPolicy.APPROVED_PRIVATE_HOSTS + ":}") String approved) {
    return EndpointPolicy.of(approved);
  }

  /** The adapters, with an organization's decrypted key. */
  @Bean
  ModelResolver.ClientFactory modelClientFactory(EnrollCheckSettings modelSettings) {
    return (connection, apiKey) -> LlmClients.create(connection, apiKey, modelSettings.requestTimeout());
  }

  @Bean
  ModelResolver modelResolver(ModelConnectionStore store, EncryptionService encryption, EndpointPolicy policy,
      ModelResolver.ClientFactory factory, EnrollCheckSettings modelSettings) {
    // NFR-04: an organization's model gets the same retry policy as the platform default.
    return new ModelResolver(store, encryption, policy, factory,
        client -> new RetryingLlmClient(client, modelSettings.maxAttempts(), modelSettings.retryBaseDelay()));
  }
}

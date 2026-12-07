package org.enrollcheck.web;

import java.net.InetAddress;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.enrollcheck.core.llm.ContentBlock;
import org.enrollcheck.core.llm.EndpointPolicy;
import org.enrollcheck.core.llm.LlmClient;
import org.enrollcheck.core.llm.LlmRequest;
import org.enrollcheck.core.llm.LlmResponse;
import org.enrollcheck.core.llm.ModelResolver;
import org.enrollcheck.core.llm.OfflineLlmClient;
import org.enrollcheck.core.llm.StopReason;
import org.enrollcheck.core.util.Json;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Test support for organization model connections: no network. Fake DNS for the endpoint policy, and a client
 * factory whose clients answer offline. Model ids starting with "no-tools" never call a tool (LM-06 must refuse
 * them); others pass the connection test and run a review like the offline model, reporting their own id. Calls
 * and the keys each model received are recorded for LM-07 and LM-09 checks.
 */
@Configuration
class ModelTestSupport {

  static final Map<String, AtomicInteger> CALLS = new ConcurrentHashMap<>();
  static final Map<String, String> KEYS = new ConcurrentHashMap<>();

  static int calls(String modelId) {
    return CALLS.getOrDefault(modelId, new AtomicInteger()).get();
  }

  @Bean
  @Primary
  EndpointPolicy testEndpointPolicy() {
    Map<String, String> dns = Map.of("models.example.org", "203.0.113.10", "other.example.org", "203.0.113.20",
        "sneaky.example.org", "10.2.3.4");
    return new EndpointPolicy(Set.of(), host -> {
      try {
        return dns.containsKey(host) ? List.of(InetAddress.getByName(dns.get(host))) : List.of();
      } catch (java.net.UnknownHostException e) {
        return List.of();
      }
    });
  }

  @Bean
  @Primary
  ModelResolver.ClientFactory testModelClientFactory() {
    return (connection, apiKey) -> {
      if (apiKey != null) {
        KEYS.put(connection.modelId(), apiKey);
      }
      var offline = new OfflineLlmClient();
      return new LlmClient() {
        @Override
        public CompletionStage<LlmResponse> complete(LlmRequest request) {
          CALLS.computeIfAbsent(connection.modelId(), k -> new AtomicInteger()).incrementAndGet();
          boolean check = request.tools().stream().anyMatch(t -> t.name().equals("record_check"));
          if (connection.modelId().startsWith("no-tools")) {
            return CompletableFuture.completedFuture(new LlmResponse(List.of(new ContentBlock.Text("ok")),
                StopReason.END_TURN, connection.modelId(), 1, 1, 0, null));
          }
          if (check) {
            try {
              return CompletableFuture.completedFuture(new LlmResponse(List.of(new ContentBlock.ToolUse("t1",
                  "record_check", Json.mapper().readTree("{\"answer\":\"ok\",\"number\":7}"))), StopReason.TOOL_USE,
                  connection.modelId(), 1, 1, 0, null));
            } catch (java.io.IOException e) {
              throw new java.io.UncheckedIOException(e);
            }
          }
          return offline.complete(request);
        }

        @Override
        public String model() {
          return connection.modelId();
        }

        @Override
        public String provider() {
          return connection.provider();
        }
      };
    };
  }
}

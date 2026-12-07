package org.enrollcheck.core.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetAddress;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.enrollcheck.core.secrets.AesGcmEncryptionService;
import org.enrollcheck.core.store.InMemoryModelConnectionStore;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.OrgModelConnection;
import org.enrollcheck.core.testkit.FakeLlmClient;
import org.junit.jupiter.api.Test;

/** LM-03, LM-07, LM-08, LM-09: each organization and role gets its own connection, or the platform default. */
class ModelResolverTest {

  private final InMemoryModelConnectionStore store = new InMemoryModelConnectionStore();
  private final AesGcmEncryptionService encryption = new AesGcmEncryptionService(key());
  private final List<String> built = new ArrayList<>();
  private final java.util.Map<String, String> dns = new java.util.HashMap<>(java.util.Map.of(
      "a.example.org", "203.0.113.1", "b.example.org", "203.0.113.2"));
  private final EndpointPolicy policy = new EndpointPolicy(Set.of(), host -> {
    try {
      return dns.containsKey(host) ? List.of(InetAddress.getByName(dns.get(host))) : List.of();
    } catch (java.net.UnknownHostException e) {
      return List.of();
    }
  });
  private final ModelResolver resolver = new ModelResolver(store, encryption, policy, (connection, apiKey) -> {
    built.add(connection.modelId() + " key=" + apiKey);
    return new LlmClient() {
      @Override
      public java.util.concurrent.CompletionStage<LlmResponse> complete(LlmRequest request) {
        return new FakeLlmClient().complete(request);
      }

      @Override
      public String model() {
        return connection.modelId();
      }
    };
  }, c -> c);

  private static String key() {
    byte[] k = new byte[32];
    new SecureRandom().nextBytes(k);
    return Base64.getEncoder().encodeToString(k);
  }

  private void save(OrgId org, ModelRole role, String model, String apiKey, String host, Instant at) {
    store.save(new OrgModelConnection(UUID.randomUUID(), org, role, ModelConnection.OPENAI_COMPATIBLE,
        "https://" + host + "/v1", model,
        apiKey == null ? null : encryption.encrypt(apiKey, OrgModelConnection.keyContext(org, role)),
        new ModelConnection.Capabilities(true, true, Set.of()), at, at));
  }

  @Test
  void eachOrganizationGetsItsOwnConnectionAndOthersTheDefault() {
    OrgId a = OrgId.random();
    OrgId b = OrgId.random();
    OrgId fresh = OrgId.random();
    save(a, ModelRole.REVIEWER, "model-a", "sk-a", "a.example.org", Instant.now());
    save(b, ModelRole.REVIEWER, "model-b", "sk-b", "b.example.org", Instant.now());
    save(b, ModelRole.JUDGE, "judge-b", null, "b.example.org", Instant.now());

    assertThat(resolver.client(a, ModelRole.REVIEWER)).hasValueSatisfying(c -> assertThat(c.model()).isEqualTo("model-a"));
    assertThat(resolver.client(a, ModelRole.JUDGE)).as("each role falls back on its own").isEmpty();
    assertThat(resolver.client(b, ModelRole.REVIEWER)).hasValueSatisfying(c -> assertThat(c.model()).isEqualTo("model-b"));
    assertThat(resolver.client(b, ModelRole.JUDGE)).hasValueSatisfying(c -> assertThat(c.model()).isEqualTo("judge-b"));
    assertThat(resolver.forOrg(fresh).any()).as("LM-02: the platform default").isFalse();
    // Each client got its own organization's key, decrypted with its own context; a keyless server gets none.
    assertThat(built).containsExactlyInAnyOrder("model-a key=sk-a", "model-b key=sk-b", "judge-b key=null");
  }

  @Test
  void aClientIsReusedUntilItsConnectionChanges() {
    OrgId a = OrgId.random();
    Instant t = Instant.parse("2026-12-05T10:00:00Z");
    save(a, ModelRole.REVIEWER, "model-a", "sk-a", "a.example.org", t);
    var first = resolver.client(a, ModelRole.REVIEWER).orElseThrow();
    assertThat(resolver.client(a, ModelRole.REVIEWER)).containsSame(first);
    save(a, ModelRole.REVIEWER, "model-a2", "sk-a2", "a.example.org", t.plusSeconds(60));
    assertThat(resolver.client(a, ModelRole.REVIEWER)).hasValueSatisfying(c -> assertThat(c.model()).isEqualTo("model-a2"));
    store.delete(a, ModelRole.REVIEWER);
    assertThat(resolver.client(a, ModelRole.REVIEWER)).isEmpty();
  }

  @Test
  void aKeyCopiedIntoAnotherOrganizationsRowCannotBeUsed() {
    OrgId a = OrgId.random();
    OrgId b = OrgId.random();
    String aKey = encryption.encrypt("sk-a", OrgModelConnection.keyContext(a, ModelRole.REVIEWER));
    Instant now = Instant.now();
    store.save(new OrgModelConnection(UUID.randomUUID(), b, ModelRole.REVIEWER, ModelConnection.OPENAI_COMPATIBLE,
        "https://b.example.org/v1", "model-b", aKey, new ModelConnection.Capabilities(true, true, Set.of()), now, now));
    assertThatThrownBy(() -> resolver.client(b, ModelRole.REVIEWER)).isInstanceOf(IllegalStateException.class)
        .hasMessageNotContaining("sk-a");
  }

  @Test
  void anAddressThatTurnedPrivateIsRefusedWhenTheClientIsBuilt() {
    OrgId a = OrgId.random();
    save(a, ModelRole.REVIEWER, "model-a", "sk-a", "a.example.org", Instant.now());
    dns.put("a.example.org", "10.0.0.5");
    assertThatThrownBy(() -> resolver.client(a, ModelRole.REVIEWER)).isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("private network").hasMessageNotContaining("sk-a");
    assertThat(built).isEmpty();
  }
}

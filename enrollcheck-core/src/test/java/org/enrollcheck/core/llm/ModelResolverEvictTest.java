package org.enrollcheck.core.llm;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetAddress;
import java.security.SecureRandom;
import java.time.Instant;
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

/** DR-16: evicting an organization drops its cached clients (with their decrypted keys) and no other's. */
class ModelResolverEvictTest {

  @Test
  void evictDropsOnlyThatOrganizationsClients() throws Exception {
    byte[] k = new byte[32];
    new SecureRandom().nextBytes(k);
    var encryption = new AesGcmEncryptionService(Base64.getEncoder().encodeToString(k));
    var store = new InMemoryModelConnectionStore();
    var ip = InetAddress.getByName("203.0.113.1");
    var resolver = new ModelResolver(store, encryption, new EndpointPolicy(Set.of(), host -> List.of(ip)),
        (connection, apiKey) -> new FakeLlmClient(), c -> c);
    OrgId a = OrgId.random();
    OrgId b = OrgId.random();
    for (OrgId o : List.of(a, b)) {
      Instant at = Instant.now();
      store.save(new OrgModelConnection(UUID.randomUUID(), o, ModelRole.REVIEWER, ModelConnection.OPENAI_COMPATIBLE,
          "https://m.example.org/v1", "m", encryption.encrypt("sk-" + o, OrgModelConnection.keyContext(o,
              ModelRole.REVIEWER)), new ModelConnection.Capabilities(true, true, Set.of()), at, at));
      resolver.forOrg(o);
    }
    assertThat(resolver.cached(a)).isEqualTo(1);
    resolver.evict(a);
    assertThat(resolver.cached(a)).isZero();
    assertThat(resolver.cached(b)).isEqualTo(1);
  }
}

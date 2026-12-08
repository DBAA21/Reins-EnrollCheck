package org.enrollcheck.core.llm;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;
import org.enrollcheck.core.secrets.EncryptionService;
import org.enrollcheck.core.store.ModelConnectionStore;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.OrgModelConnection;

/**
 * LM-03, LM-09: which client a review of an organization uses for a role. An organization's own connection when it
 * saved one, otherwise empty, and the caller uses the platform default (LM-02). Each role falls back on its own. The
 * key is decrypted with the organization and role as context (LM-07) and the base URL is checked again (LM-08) when a
 * client is built; clients are reused until the connection changes. Blocking (store and DNS): call it from a web or
 * blocking thread, never from an actor.
 */
public final class ModelResolver {

  /** Builds a client for a connection and its decrypted key (null when it has none). */
  @FunctionalInterface
  public interface ClientFactory {
    LlmClient create(ModelConnection connection, String apiKey);
  }

  private record Cached(Instant updatedAt, LlmClient client) {}

  private final ModelConnectionStore store;
  private final EncryptionService encryption;
  private final EndpointPolicy policy;
  private final ClientFactory factory;
  private final UnaryOperator<LlmClient> wrap;
  private final Map<String, Cached> cache = new ConcurrentHashMap<>();

  /**
   * @param wrap applied to every client built (the retry policy, NFR-04)
   */
  public ModelResolver(ModelConnectionStore store, EncryptionService encryption, EndpointPolicy policy,
      ClientFactory factory, UnaryOperator<LlmClient> wrap) {
    this.store = store;
    this.encryption = encryption;
    this.policy = policy;
    this.factory = factory;
    this.wrap = wrap;
  }

  /**
   * The organization's own client for {@code role}, or empty for the platform default.
   *
   * @throws IllegalStateException when the saved connection can't be used any more (its address is now refused, or
   *     its key can't be decrypted); the message is safe to log and names no key
   */
  public Optional<LlmClient> client(OrgId orgId, ModelRole role) {
    Optional<OrgModelConnection> saved = store.find(orgId, role);
    String key = orgId + "|" + role;
    if (saved.isEmpty()) {
      cache.remove(key);
      return Optional.empty();
    }
    OrgModelConnection c = saved.get();
    Cached hit = cache.get(key);
    if (hit != null && hit.updatedAt().equals(c.updatedAt())) {
      return Optional.of(hit.client());
    }
    if (c.baseUrl() != null) {
      policy.problem(c.baseUrl()).ifPresent(p -> {
        throw new IllegalStateException("The " + role.name().toLowerCase(java.util.Locale.ROOT)
            + " model connection can't be used: " + p);
      });
    }
    String apiKey = c.encryptedKey() == null ? null
        : encryption.decrypt(c.encryptedKey(), OrgModelConnection.keyContext(orgId, role));
    LlmClient client = wrap.apply(factory.create(c.connection(), apiKey));
    cache.put(key, new Cached(c.updatedAt(), client));
    return Optional.of(client);
  }

  /** DR-16: drops the organization's cached clients (they hold its decrypted keys). */
  public void evict(OrgId orgId) {
    cache.keySet().removeIf(k -> k.startsWith(orgId + "|"));
  }

  /** How many clients are cached for the organization. For tests. */
  public int cached(OrgId orgId) {
    return (int) cache.keySet().stream().filter(k -> k.startsWith(orgId + "|")).count();
  }

  /** Both roles at once. */
  public record OrgClients(Optional<LlmClient> reviewer, Optional<LlmClient> judge) {
    public boolean any() {
      return reviewer.isPresent() || judge.isPresent();
    }
  }

  public OrgClients forOrg(OrgId orgId) {
    return new OrgClients(client(orgId, ModelRole.REVIEWER), client(orgId, ModelRole.JUDGE));
  }
}

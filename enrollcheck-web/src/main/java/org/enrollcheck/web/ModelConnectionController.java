package org.enrollcheck.web;

import java.security.Principal;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.enrollcheck.core.config.EnrollCheckSettings;
import org.enrollcheck.core.llm.ConnectionCheck;
import org.enrollcheck.core.llm.EndpointPolicy;
import org.enrollcheck.core.llm.ModelConnection;
import org.enrollcheck.core.llm.ModelResolver;
import org.enrollcheck.core.llm.ModelRole;
import org.enrollcheck.core.secrets.EncryptionService;
import org.enrollcheck.core.store.ModelConnectionStore;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.OrgModelConnection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Model connection screen's API (LM-03, LM-06, LM-07, LM-08; Org admins only, AC-04). An organization connects
 * its own model per role or keeps the platform default (LM-02). A connection is saved only after the server has
 * tested it (one tool call with schema-valid input); its base URL must be HTTPS and not on a private network unless
 * the platform approved the host. The API key is stored encrypted, bound to the organization and role, and is never
 * returned: responses say only whether one is saved. Shapes as agreed with the frontend (F4).
 */
@RestController
@RequestMapping("/api/admin/model-connections")
public class ModelConnectionController {

  private static final Logger log = LoggerFactory.getLogger(ModelConnectionController.class);
  static final int MAX_MODEL_ID = 200;
  static final int MAX_URL = 500;
  static final int MAX_KEY = 500;

  public record Capabilities(boolean toolCalling, boolean jsonSchemaOutput, boolean samplingParams) {
    static Capabilities of(ModelConnection.Capabilities c) {
      return new Capabilities(c.toolCalling(), c.jsonSchemaOutput(), !c.acceptedSampling().isEmpty());
    }
  }

  /** A saved connection; never its key. */
  public record ConnectionView(String provider, String baseUrl, String modelId, boolean keySet,
      Capabilities capabilities, String testedAt) {}

  public record RoleView(String role, ConnectionView connection) {}

  public record PlatformDefault(String provider, String modelId) {}

  public record Connections(PlatformDefault platformDefault, List<RoleView> roles) {}

  public record Input(String role, String provider, String baseUrl, String modelId, String apiKey) {}

  public record TestResult(boolean ok, Capabilities capabilities, List<String> problems) {}

  private final ModelConnectionStore store;
  private final EncryptionService encryption;
  private final EndpointPolicy policy;
  private final ModelResolver.ClientFactory clients;
  private final EnrollCheckSettings settings;
  private final Duration testTimeout;
  private final Clock clock = Clock.systemUTC();

  public ModelConnectionController(ModelConnectionStore store, EncryptionService encryption, EndpointPolicy policy,
      ModelResolver.ClientFactory clients, EnrollCheckSettings modelSettings,
      @Value("${enrollcheck.web.connection-test-timeout:30s}") Duration testTimeout) {
    this.store = store;
    this.encryption = encryption;
    this.policy = policy;
    this.clients = clients;
    this.settings = modelSettings;
    this.testTimeout = testTimeout;
  }

  @GetMapping
  public Connections list(Principal principal) {
    OrgId orgId = CurrentOrg.of(principal);
    List<RoleView> roles = new ArrayList<>();
    for (ModelRole role : ModelRole.values()) {
      roles.add(new RoleView(role.name(), store.find(orgId, role).map(ModelConnectionController::view).orElse(null)));
    }
    var platform = settings.defaultConnection();
    return new Connections(new PlatformDefault(apiProvider(platform.provider()), platform.modelId()), roles);
  }

  /** LM-06: tests a connection without saving it. A missing key means the one saved for that role. */
  @PostMapping("/test")
  public TestResult test(@RequestBody(required = false) Input body, Principal principal) {
    OrgId orgId = CurrentOrg.of(principal);
    ModelRole role = role(body == null ? null : body.role());
    var checked = check(orgId, role, body);
    return result(checked.result());
  }

  /** Tests again on the server, then saves (LM-06): a connection that fails the test is never stored. */
  @PutMapping("/{role}")
  public ConnectionView save(@PathVariable("role") String roleName, @RequestBody(required = false) Input body,
      Principal principal) {
    OrgId orgId = CurrentOrg.of(principal);
    ModelRole role = role(roleName);
    var checked = check(orgId, role, body);
    if (!checked.result().ok()) {
      throw new InvalidInputException(checked.result().problems());
    }
    var now = clock.instant();
    String sealed = checked.newKey() != null
        ? encryption.encrypt(checked.newKey(), OrgModelConnection.keyContext(orgId, role)) : checked.savedKey();
    var saved = new OrgModelConnection(UUID.randomUUID(), orgId, role, checked.connection().provider(),
        checked.connection().baseUrl(), checked.connection().modelId(), sealed, checked.result().capabilities(), now,
        now);
    store.save(saved);
    log.info("Saved the {} model connection ({} {})", role, saved.provider(), saved.modelId());
    return view(saved);
  }

  /** Back to the platform default for that role. */
  @DeleteMapping("/{role}")
  public ResponseEntity<Void> remove(@PathVariable("role") String roleName, Principal principal) {
    OrgId orgId = CurrentOrg.of(principal);
    ModelRole role = role(roleName);
    if (store.delete(orgId, role)) {
      log.info("Removed the {} model connection; the platform default applies", role);
    }
    return ResponseEntity.noContent().build();
  }

  // ---- helpers

  private record Checked(ModelConnection connection, String newKey, String savedKey,
      ConnectionCheck.Result result) {}

  private Checked check(OrgId orgId, ModelRole role, Input body) {
    List<String> problems = new ArrayList<>();
    String provider = body == null ? null : coreProvider(body.provider());
    if (provider == null) {
      problems.add("Choose a provider: Anthropic or OpenAI-compatible.");
    }
    String modelId = body == null || body.modelId() == null ? "" : body.modelId().strip();
    if (modelId.isEmpty()) {
      problems.add("Enter the model ID.");
    } else if (modelId.length() > MAX_MODEL_ID) {
      problems.add("The model ID is too long.");
    }
    String baseUrl = body == null || body.baseUrl() == null || body.baseUrl().isBlank() ? null : body.baseUrl().strip();
    if (ModelConnection.OPENAI_COMPATIBLE.equals(provider) && baseUrl == null) {
      problems.add("Enter the base URL of the model server.");
    }
    if (baseUrl != null && baseUrl.length() > MAX_URL) {
      problems.add("The base URL is too long.");
    }
    if (ModelConnection.ANTHROPIC.equals(provider) && baseUrl != null) {
      problems.add(org.enrollcheck.core.llm.LlmClients.ANTHROPIC_NO_BASE_URL);
    }
    String newKey = body == null || body.apiKey() == null || body.apiKey().isBlank() ? null : body.apiKey().strip();
    if (newKey != null && newKey.length() > MAX_KEY) {
      problems.add("The API key is too long.");
    }
    // LM-07: a saved key is reused only for the same provider and base URL. Otherwise an admin could send it to a
    // server of their choosing without ever seeing it.
    var saved = store.find(orgId, role);
    boolean sameTarget = saved.isPresent() && saved.get().provider().equals(provider)
        && java.util.Objects.equals(saved.get().baseUrl(), baseUrl);
    String savedKey = sameTarget ? saved.get().encryptedKey() : null;
    if (newKey == null && saved.isPresent() && saved.get().encryptedKey() != null && !sameTarget) {
      problems.add("Enter the API key again: the provider or base URL changed.");
    } else if (ModelConnection.ANTHROPIC.equals(provider) && newKey == null && savedKey == null) {
      problems.add("Enter the API key.");
    }
    if (!problems.isEmpty()) {
      throw new InvalidInputException(problems);
    }
    var connection = new ModelConnection(provider, modelId, null, Map.of(),
        new ModelConnection.Capabilities(false, false, java.util.Set.of()), baseUrl);
    // LM-08 before anything is sent anywhere.
    if (baseUrl != null) {
      var refused = policy.problem(baseUrl);
      if (refused.isPresent()) {
        return new Checked(connection, newKey, savedKey, new ConnectionCheck.Result(false,
            new ModelConnection.Capabilities(false, false, java.util.Set.of()), List.of(refused.get())));
      }
    }
    String key = newKey != null ? newKey
        : savedKey == null ? null : encryption.decrypt(savedKey, OrgModelConnection.keyContext(orgId, role));
    var result = ConnectionCheck.run(connection, c -> clients.create(c, key), testTimeout);
    return new Checked(connection, newKey, savedKey, result);
  }

  private static TestResult result(ConnectionCheck.Result r) {
    return new TestResult(r.ok(), Capabilities.of(r.capabilities()), r.problems());
  }

  private static ConnectionView view(OrgModelConnection c) {
    return new ConnectionView(apiProvider(c.provider()), c.baseUrl(), c.modelId(), c.encryptedKey() != null,
        Capabilities.of(c.capabilities()), c.testedAt().toString());
  }

  private static ModelRole role(String name) {
    try {
      return ModelRole.valueOf(name == null ? "" : name.strip().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException e) {
      throw new NotFoundException("There is no model role " + name + ". Use REVIEWER or JUDGE.");
    }
  }

  /** The API's names (ANTHROPIC, OPENAI_COMPATIBLE) for the core's providers. */
  static String apiProvider(String core) {
    return core == null ? null : core.toUpperCase(Locale.ROOT).replace('-', '_');
  }

  static String coreProvider(String api) {
    if (api == null) {
      return null;
    }
    return switch (api.strip().toUpperCase(Locale.ROOT)) {
      case "ANTHROPIC" -> ModelConnection.ANTHROPIC;
      case "OPENAI_COMPATIBLE" -> ModelConnection.OPENAI_COMPATIBLE;
      default -> null;
    };
  }
}

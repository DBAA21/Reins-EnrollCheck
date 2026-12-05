package org.enrollcheck.core.store;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.enrollcheck.core.llm.ModelConnection;
import org.enrollcheck.core.llm.ModelRole;

/**
 * An organization's own model for one role (LM-03). The API key is kept only encrypted, bound to the organization and
 * role (LM-07); null when the server needs none. Capabilities are what the last connection test found (LM-06).
 */
public record OrgModelConnection(UUID id, OrgId orgId, ModelRole role, String provider, String baseUrl,
    String modelId, String encryptedKey, ModelConnection.Capabilities capabilities, Instant testedAt,
    Instant updatedAt) {

  public OrgModelConnection {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(orgId, "orgId");
    Objects.requireNonNull(role, "role");
    Objects.requireNonNull(provider, "provider");
    Objects.requireNonNull(modelId, "modelId");
    Objects.requireNonNull(capabilities, "capabilities");
    Objects.requireNonNull(testedAt, "testedAt");
    Objects.requireNonNull(updatedAt, "updatedAt");
    baseUrl = baseUrl == null || baseUrl.isBlank() ? null : baseUrl;
  }

  /** What the encrypted key is bound to (EncryptionService context). */
  public static String keyContext(OrgId orgId, ModelRole role) {
    return orgId + "|" + role.name();
  }

  /** The connection to call, without its key. Organization connections send no sampling settings. */
  public ModelConnection connection() {
    return new ModelConnection(provider, modelId, null, java.util.Map.of(), capabilities, baseUrl);
  }
}

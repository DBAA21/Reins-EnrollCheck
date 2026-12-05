package org.enrollcheck.core.secrets;

/**
 * DR-09: encrypts secrets kept at rest, such as an organization's model API key (LM-06, M5). Nothing outside an
 * implementation of this interface holds a crypto key or uses a cipher. v1 is {@link AesGcmEncryptionService} with a
 * key from an environment variable; a cloud key service can replace it with no change to its callers.
 */
public interface EncryptionService {

  /** Answers text that is safe to store; it carries what decrypting it needs, except the key. */
  default String encrypt(String plaintext) {
    return encrypt(plaintext, "");
  }

  /**
   * As {@link #encrypt(String)}, bound to {@code context} (for example {@code <orgId>|REVIEWER}): it decrypts only
   * with the same context, so a value copied into another organization's row is useless there.
   */
  String encrypt(String plaintext, String context);

  /**
   * Answers the original text.
   *
   * @throws IllegalStateException when the text was not made by this service with this key, or was changed
   */
  default String decrypt(String ciphertext) {
    return decrypt(ciphertext, "");
  }

  /**
   * As {@link #decrypt(String)}, for a value encrypted with this {@code context}.
   *
   * @throws IllegalStateException also when the context differs
   */
  String decrypt(String ciphertext, String context);
}

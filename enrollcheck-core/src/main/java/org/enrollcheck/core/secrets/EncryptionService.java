package org.enrollcheck.core.secrets;

/**
 * DR-09: encrypts secrets kept at rest, such as an organization's model API key (LM-06, M5). Nothing outside an
 * implementation of this interface holds a crypto key or uses a cipher. v1 is {@link AesGcmEncryptionService} with a
 * key from an environment variable; a cloud key service can replace it with no change to its callers.
 */
public interface EncryptionService {

  /** Answers text that is safe to store; it carries what decrypting it needs, except the key. */
  String encrypt(String plaintext);

  /**
   * Answers the original text.
   *
   * @throws IllegalStateException when the text was not made by this service with this key, or was changed
   */
  String decrypt(String ciphertext);
}

package org.enrollcheck.core.secrets;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * DR-09 v1: AES-256-GCM with a key from {@code ENROLLCHECK_ENCRYPTION_KEY} (32 bytes, base64). Every value gets a
 * fresh 12-byte nonce; the stored text is {@code v1:} plus base64 of nonce and ciphertext (with its tag), so a later
 * scheme can be told apart. A changed value or another key fails to decrypt.
 */
public final class AesGcmEncryptionService implements EncryptionService {

  /** The environment variable that holds the key. */
  public static final String KEY_VARIABLE = "ENROLLCHECK_ENCRYPTION_KEY";

  private static final String PREFIX = "v1:";
  private static final int NONCE_BYTES = 12;
  private static final int TAG_BITS = 128;

  private final SecretKey key;
  private final SecureRandom random = new SecureRandom();

  /**
   * @param base64Key 32 bytes, base64-encoded (for example {@code openssl rand -base64 32})
   * @throws IllegalArgumentException when the key is missing or not 32 bytes; the message never contains the key
   */
  public AesGcmEncryptionService(String base64Key) {
    byte[] raw;
    try {
      raw = Base64.getDecoder().decode(base64Key == null ? "" : base64Key.strip());
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException(KEY_VARIABLE + " is not valid base64.");
    }
    if (raw.length != 32) {
      throw new IllegalArgumentException(KEY_VARIABLE + " must be 32 bytes, base64-encoded (openssl rand -base64 32).");
    }
    this.key = new SecretKeySpec(raw, "AES");
  }

  @Override
  public String encrypt(String plaintext, String context) {
    byte[] nonce = new byte[NONCE_BYTES];
    random.nextBytes(nonce);
    try {
      Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
      c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, nonce));
      c.updateAAD(aad(context));
      byte[] sealed = c.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
      return PREFIX + Base64.getEncoder().encodeToString(
          ByteBuffer.allocate(nonce.length + sealed.length).put(nonce).put(sealed).array());
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("Encryption failed.", e);
    }
  }

  @Override
  public String decrypt(String ciphertext, String context) {
    if (ciphertext == null || !ciphertext.startsWith(PREFIX)) {
      throw new IllegalStateException("Not an encrypted value of this service.");
    }
    try {
      byte[] all = Base64.getDecoder().decode(ciphertext.substring(PREFIX.length()));
      if (all.length <= NONCE_BYTES) {
        throw new IllegalStateException("The encrypted value is damaged.");
      }
      Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
      c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, all, 0, NONCE_BYTES));
      c.updateAAD(aad(context));
      return new String(c.doFinal(all, NONCE_BYTES, all.length - NONCE_BYTES), StandardCharsets.UTF_8);
    } catch (GeneralSecurityException | IllegalArgumentException e) {
      // Wrong key, or a changed value: the GCM tag doesn't match.
      throw new IllegalStateException(
          "The encrypted value could not be decrypted (wrong key, wrong context or changed value).");
    }
  }

  /** The context is authenticated, not encrypted: GCM's associated data. An empty context adds none. */
  private static byte[] aad(String context) {
    return (context == null ? "" : context).getBytes(StandardCharsets.UTF_8);
  }
}

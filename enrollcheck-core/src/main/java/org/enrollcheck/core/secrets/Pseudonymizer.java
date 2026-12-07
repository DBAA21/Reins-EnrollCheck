package org.enrollcheck.core.secrets;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * DR-14 (owner decision Q4): a keyed, one-way pseudonym of a value, HMAC-SHA256 with a server key. Sign-in attempts
 * store an email or an IP address only this way, so the table alone reveals neither (a plain SHA-256 of an email can
 * be reversed by guessing). Crypto stays in this package (DR-09).
 */
public final class Pseudonymizer {

  private final SecretKeySpec key;

  /** {@code secret}: the server key's text (from the environment); at least 16 characters. */
  public Pseudonymizer(String secret) {
    Objects.requireNonNull(secret, "secret");
    if (secret.strip().length() < 16) {
      throw new IllegalArgumentException("the pseudonym key must be at least 16 characters");
    }
    this.key = new SecretKeySpec(secret.strip().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
  }

  /** The value's pseudonym, as 64 hex characters. */
  public String of(String value) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(key);
      return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException | InvalidKeyException e) {
      throw new IllegalStateException("HmacSHA256 is not available", e);
    }
  }
}

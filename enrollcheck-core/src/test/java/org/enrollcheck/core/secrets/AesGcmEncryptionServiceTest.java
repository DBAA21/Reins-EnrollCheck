package org.enrollcheck.core.secrets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.SecureRandom;
import java.util.Base64;
import org.junit.jupiter.api.Test;

/** DR-09: AES-GCM round trip, a fresh nonce each time, and refusal of a wrong key or a changed value. */
class AesGcmEncryptionServiceTest {

  private static String key() {
    byte[] k = new byte[32];
    new SecureRandom().nextBytes(k);
    return Base64.getEncoder().encodeToString(k);
  }

  @Test
  void roundTrips() {
    var s = new AesGcmEncryptionService(key());
    String sealed = s.encrypt("sk-test-value ✓");
    assertThat(sealed).startsWith("v1:").doesNotContain("sk-test-value");
    assertThat(s.decrypt(sealed)).isEqualTo("sk-test-value ✓");
  }

  @Test
  void everyValueGetsAFreshNonce() {
    var s = new AesGcmEncryptionService(key());
    assertThat(s.encrypt("same")).isNotEqualTo(s.encrypt("same"));
  }

  @Test
  void aWrongKeyFails() {
    String sealed = new AesGcmEncryptionService(key()).encrypt("secret");
    assertThatThrownBy(() -> new AesGcmEncryptionService(key()).decrypt(sealed))
        .isInstanceOf(IllegalStateException.class).hasMessageContaining("wrong key");
  }

  /** A value bound to one organization's row can't be used in another's. */
  @Test
  void aValueDecryptsOnlyWithItsContext() {
    var s = new AesGcmEncryptionService(key());
    String sealed = s.encrypt("sk-org-a", "org-a|REVIEWER");
    assertThat(s.decrypt(sealed, "org-a|REVIEWER")).isEqualTo("sk-org-a");
    assertThatThrownBy(() -> s.decrypt(sealed, "org-b|REVIEWER")).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> s.decrypt(sealed)).isInstanceOf(IllegalStateException.class);
    assertThat(s.decrypt(s.encrypt("plain"))).as("no context still works").isEqualTo("plain");
  }

  @Test
  void aChangedValueFails() {
    var s = new AesGcmEncryptionService(key());
    String sealed = s.encrypt("secret");
    char last = sealed.charAt(sealed.length() - 2);
    String changed = sealed.substring(0, sealed.length() - 2) + (last == 'A' ? 'B' : 'A') + sealed.charAt(sealed.length() - 1);
    assertThatThrownBy(() -> s.decrypt(changed)).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> s.decrypt("plain")).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void aBadKeyIsRefusedWithoutEchoingIt() {
    assertThatThrownBy(() -> new AesGcmEncryptionService("c2hvcnQ=")).isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("32 bytes").hasMessageNotContaining("c2hvcnQ=");
    assertThatThrownBy(() -> new AesGcmEncryptionService(null)).isInstanceOf(IllegalArgumentException.class);
  }
}

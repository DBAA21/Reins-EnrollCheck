package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.SecureRandom;
import java.util.Base64;
import org.junit.jupiter.api.Test;

/** DR-09: without a key the service refuses to work; with one it round-trips. */
class SystemServicesConfigTest {

  /** A random key made for one test run; never a fixed value in the repository. */
  static String freshKey() {
    byte[] k = new byte[32];
    new SecureRandom().nextBytes(k);
    return Base64.getEncoder().encodeToString(k);
  }

  @Test
  void withoutAKeyNothingIsEncrypted() {
    var service = new SystemServicesConfig().encryptionService("");
    assertThatThrownBy(() -> service.encrypt("secret")).isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("ENROLLCHECK_ENCRYPTION_KEY");
  }

  @Test
  void withAKeyValuesRoundTrip() {
    var service = new SystemServicesConfig().encryptionService(freshKey());
    assertThat(service.decrypt(service.encrypt("secret"))).isEqualTo("secret");
  }
}

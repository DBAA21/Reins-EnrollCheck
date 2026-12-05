package org.enrollcheck.web;

import java.time.Clock;
import org.enrollcheck.core.notify.Notifier;
import org.enrollcheck.core.notify.OutboxNotifier;
import org.enrollcheck.core.secrets.AesGcmEncryptionService;
import org.enrollcheck.core.secrets.EncryptionService;
import org.enrollcheck.core.store.OutboxStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The adapters behind the deployment-readiness interfaces: system email through the Notifier (DR-10, v1 the outbox)
 * and secrets at rest through the EncryptionService (DR-09, v1 a key from {@code ENROLLCHECK_ENCRYPTION_KEY}).
 */
@Configuration
public class SystemServicesConfig {

  /** DR-13: no malware scanner yet; a real one replaces this bean. */
  @Bean
  UploadScanner uploadScanner() {
    return UploadScanner.NONE;
  }

  @Bean
  Notifier notifier(OutboxStore outbox) {
    return new OutboxNotifier(outbox, Clock.systemUTC());
  }

  /**
   * Prod requires the key (RequiredSettings). Elsewhere, without a key, the service exists but refuses to work, so
   * nothing is ever stored with a made-up key that a restart would lose.
   */
  @Bean
  EncryptionService encryptionService(@Value("${" + AesGcmEncryptionService.KEY_VARIABLE + ":}") String key) {
    if (key == null || key.isBlank()) {
      return new EncryptionService() {
        @Override
        public String encrypt(String plaintext, String context) {
          throw missing();
        }

        @Override
        public String decrypt(String ciphertext, String context) {
          throw missing();
        }

        private IllegalStateException missing() {
          return new IllegalStateException("Set " + AesGcmEncryptionService.KEY_VARIABLE
              + " (openssl rand -base64 32) to store secrets.");
        }
      };
    }
    return new AesGcmEncryptionService(key);
  }
}

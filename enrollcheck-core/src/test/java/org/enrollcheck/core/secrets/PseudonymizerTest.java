package org.enrollcheck.core.secrets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** DR-14: keyed, stable pseudonyms that don't show the value and differ between keys. */
class PseudonymizerTest {

  @Test
  void theSameValueAndKeyGiveTheSamePseudonymAndAnotherKeyAnother() {
    var a = new Pseudonymizer("key-number-one-0123456789");
    var b = new Pseudonymizer("key-number-two-0123456789");
    String p = a.of("dana@example.org");
    assertThat(p).matches("[0-9a-f]{64}").isEqualTo(a.of("dana@example.org")).doesNotContain("dana");
    assertThat(b.of("dana@example.org")).isNotEqualTo(p);
    assertThat(a.of("alex@example.org")).isNotEqualTo(p);
  }

  @Test
  void aShortKeyIsRefused() {
    assertThatThrownBy(() -> new Pseudonymizer("short")).isInstanceOf(IllegalArgumentException.class);
  }
}

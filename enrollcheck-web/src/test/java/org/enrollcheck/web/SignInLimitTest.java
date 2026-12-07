package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;
import org.enrollcheck.core.store.InMemorySignInAttemptStore;
import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * DR-14 (owner decision Q4, review finding 12): 5 failed sign-ins per account and a set number per address in 15
 * minutes, then 429 with Retry-After for 15 minutes, the password unchecked; unknown emails alike; a success resets the
 * account; parallel attempts can't slip past; only HMAC pseudonyms are stored. Own context (lower address limit) and
 * its own clock.
 */
@SpringBootTest(properties = "enrollcheck.web.sign-in.ip-limit=12")
@AutoConfigureMockMvc
class SignInLimitTest {

  @TempDir static Path data;

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("enrollcheck.web.data-dir", () -> data.toString());
  }

  /** A clock the test moves. */
  static final class TestClock extends Clock {
    final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-06T10:00:00Z"));

    void advance(Duration d) {
      now.updateAndGet(t -> t.plus(d));
    }

    @Override
    public Instant instant() {
      return now.get();
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }
  }

  @TestConfiguration
  static class Clocks {
    @Bean
    @Primary
    TestClock testClock() {
      return new TestClock();
    }
  }

  static final String SEED = "test-only-seed-password";

  @Autowired MockMvc mvc;
  @Autowired TestClock clock;
  @Autowired InMemorySignInAttemptStore attempts;

  private MockHttpServletResponse login(String email, String password, String ip) throws Exception {
    return mvc.perform(post("/api/auth/login").contentType("application/json")
            .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}")
            .with(r -> {
              r.setRemoteAddr(ip);
              return r;
            }))
        .andReturn().getResponse();
  }

  private static String ip() {
    return "10.9." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250);
  }

  private static JsonNode body(MockHttpServletResponse r) throws Exception {
    return Json.mapper().readTree(r.getContentAsString());
  }

  @Test
  void fiveFailuresLockTheAccountForFifteenMinutesWithoutCheckingThePassword() throws Exception {
    String ip = ip();
    for (int i = 0; i < 5; i++) {
      assertThat(login("dana@example.org", "wrong-" + i, ip).getStatus()).isEqualTo(401);
    }
    // The sixth attempt is refused even with the right password: it isn't checked while locked.
    var locked = login("DANA@example.org", SEED, ip());
    assertThat(locked.getStatus()).isEqualTo(429);
    assertThat(body(locked).get("message").asText())
        .isEqualTo("Too many sign-in attempts. Wait 15 minutes, then try again.");
    assertThat(Long.parseLong(locked.getHeader("Retry-After"))).isEqualTo(900);

    clock.advance(Duration.ofMinutes(14));
    assertThat(login("dana@example.org", SEED, ip()).getStatus()).isEqualTo(429);
    clock.advance(Duration.ofMinutes(1).plusSeconds(1));
    assertThat(login("dana@example.org", SEED, ip()).getStatus()).isEqualTo(200);
  }

  /** Review finding 12: an unknown email locks out the same way, with the same body and header shape. */
  @Test
  void anUnknownEmailLocksOutExactlyLikeAKnownOne() throws Exception {
    String known = "alex@example.org";
    String unknown = "nobody-" + UUID.randomUUID() + "@example.org";
    for (int i = 0; i < 5; i++) {
      assertThat(login(known, "wrong", ip()).getStatus()).isEqualTo(401);
      assertThat(login(unknown, "wrong", ip()).getStatus()).isEqualTo(401);
    }
    var a = login(known, "wrong", ip());
    var b = login(unknown, "wrong", ip());
    assertThat(b.getStatus()).isEqualTo(a.getStatus()).isEqualTo(429);
    assertThat(b.getContentAsString()).isEqualTo(a.getContentAsString());
    assertThat(b.getHeader("Retry-After")).isEqualTo(a.getHeader("Retry-After"));
    assertThat(b.getHeaderNames()).containsExactlyInAnyOrderElementsOf(a.getHeaderNames());
    clock.advance(Duration.ofMinutes(16));   // leave alex usable for the other tests
    assertThat(login(known, SEED, ip()).getStatus()).isEqualTo(200);
  }

  @Test
  void aSuccessResetsTheAccountsCount() throws Exception {
    String email = "dana@example.org";
    clock.advance(Duration.ofMinutes(16));
    for (int i = 0; i < 4; i++) {
      assertThat(login(email, "wrong", ip()).getStatus()).isEqualTo(401);
    }
    assertThat(login(email, SEED, ip()).getStatus()).isEqualTo(200);
    for (int i = 0; i < 5; i++) {
      assertThat(login(email, "wrong", ip()).getStatus()).as("failure %d after the reset", i + 1).isEqualTo(401);
    }
    assertThat(login(email, "wrong", ip()).getStatus()).isEqualTo(429);
    clock.advance(Duration.ofMinutes(16));
  }

  /** The address limit (12 in this context): failures on many accounts from one address lock that address. */
  @Test
  void manyFailuresFromOneAddressLockTheAddress() throws Exception {
    String ip = ip();
    for (int i = 0; i < 12; i++) {
      assertThat(login("someone-" + i + "-" + UUID.randomUUID() + "@example.org", "wrong", ip).getStatus())
          .isEqualTo(401);
    }
    var locked = login("fresh-" + UUID.randomUUID() + "@example.org", "wrong", ip);
    assertThat(locked.getStatus()).isEqualTo(429);
    assertThat(Long.parseLong(locked.getHeader("Retry-After"))).isEqualTo(900);
    // Another address is not affected.
    assertThat(login("fresh-" + UUID.randomUUID() + "@example.org", "wrong", ip()).getStatus()).isEqualTo(401);
  }

  /** Owner decision Q4: recorded before counting, so a parallel burst gets at most five password checks. */
  @Test
  void aParallelBurstGetsAtMostFivePasswordChecks() throws Exception {
    String email = "burst-" + UUID.randomUUID() + "@example.org";
    var pool = Executors.newFixedThreadPool(20);
    try {
      List<Future<Integer>> results = new ArrayList<>();
      for (int i = 0; i < 20; i++) {
        results.add(pool.submit((Callable<Integer>) () -> login(email, "wrong", ip()).getStatus()));
      }
      int checked = 0;
      int refused = 0;
      for (var f : results) {
        int s = f.get();
        if (s == 401) {
          checked++;
        } else if (s == 429) {
          refused++;
        }
      }
      assertThat(checked).isLessThanOrEqualTo(5);
      assertThat(checked + refused).isEqualTo(20);
    } finally {
      pool.shutdownNow();
    }
  }

  /** Owner decision Q4: the table holds only HMAC pseudonyms, never the email or the address. */
  @Test
  void onlyPseudonymsAreStored() throws Exception {
    String email = "stored-" + UUID.randomUUID() + "@example.org";
    String ip = "203.0.113.57";
    login(email, "wrong", ip);
    assertThat(attempts.all()).isNotEmpty().allSatisfy(a -> {
      assertThat(a.accountKey()).matches("[0-9a-f]{64}").doesNotContain(email).doesNotContain("stored-");
      assertThat(a.ipKey()).matches("[0-9a-f]{64}").doesNotContain(ip);
    });
  }

  /** 24-hour retention: older attempts are removed when a new one is recorded. */
  @Test
  void attemptsOlderThanADayArePurgedOnInsert() throws Exception {
    login("old-" + UUID.randomUUID() + "@example.org", "wrong", ip());
    Instant before = clock.instant();
    clock.advance(Duration.ofHours(24).plusMinutes(1));
    login("new-" + UUID.randomUUID() + "@example.org", "wrong", ip());
    assertThat(attempts.all()).allSatisfy(a -> assertThat(a.at()).isAfter(before));
  }
}

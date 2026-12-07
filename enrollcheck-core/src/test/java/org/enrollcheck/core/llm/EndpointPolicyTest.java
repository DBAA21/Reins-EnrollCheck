package org.enrollcheck.core.llm;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetAddress;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** LM-08: HTTPS only; private-network addresses are refused unless the platform approved the host. */
class EndpointPolicyTest {

  /** Fake DNS: no network in unit tests. */
  private static final Map<String, String> DNS = Map.of(
      "models.example.org", "203.0.113.10",
      "sneaky.example.org", "10.1.2.3",
      "metadata.example.org", "169.254.169.254",
      "gpu.internal", "192.168.5.5");

  private static EndpointPolicy policy(Set<String> approved) {
    return new EndpointPolicy(approved, host -> {
      try {
        String ip = DNS.get(host);
        return ip == null ? (host.matches("[0-9a-f.:]+") ? List.of(InetAddress.getByName(host)) : List.of())
            : List.of(InetAddress.getByName(ip));
      } catch (java.net.UnknownHostException e) {
        return List.of();
      }
    });
  }

  @Test
  void aPublicHttpsUrlIsAccepted() {
    assertThat(policy(Set.of()).problem("https://models.example.org/v1")).isEmpty();
    // Public addresses inside the IPv6 forms that carry IPv4 are still public.
    assertThat(policy(Set.of()).problem("https://[64:ff9b::cb00:710a]/v1")).isEmpty();
    assertThat(policy(Set.of()).problem("https://[2001:db8::1]/v1")).isEmpty();
  }

  @Test
  void onlyHttpsIsAccepted() {
    assertThat(policy(Set.of()).problem("http://models.example.org/v1")).hasValue(EndpointPolicy.NOT_HTTPS);
    assertThat(policy(Set.of()).problem("ftp://models.example.org")).hasValue(EndpointPolicy.NOT_HTTPS);
    assertThat(policy(Set.of()).problem("models.example.org")).hasValue(EndpointPolicy.NOT_HTTPS);
  }

  @Test
  void privateAddressesAreRefusedByDefault() {
    var p = policy(Set.of());
    for (String url : List.of("https://127.0.0.1/v1", "https://10.0.0.8/v1", "https://172.16.4.4/v1",
        "https://192.168.1.1/v1", "https://169.254.169.254/latest", "https://100.64.1.1/v1", "https://[::1]/v1",
        "https://[fd00::1]/v1", "https://[::ffff:10.0.0.1]/v1", "https://0.0.0.0/v1",
        "https://[::127.0.0.1]/v1", "https://[64:ff9b::a9fe:a9fe]/latest", "https://[2002:a00:1::1]/v1",
        "https://192.0.0.8/v1", "https://198.18.0.1/v1", "https://240.0.0.1/v1", "https://255.255.255.255/v1",
        "https://sneaky.example.org/v1", "https://metadata.example.org/", "https://gpu.internal/v1")) {
      assertThat(p.problem(url)).as(url).hasValue(EndpointPolicy.PRIVATE);
    }
  }

  @Test
  void aPlatformApprovedPrivateHostIsAccepted() {
    var p = policy(Set.of("gpu.internal", " 10.0.0.8 "));
    assertThat(p.problem("https://gpu.internal/v1")).isEmpty();
    assertThat(p.problem("https://10.0.0.8/v1")).isEmpty();
    assertThat(p.problem("https://sneaky.example.org/v1")).as("not approved").hasValue(EndpointPolicy.PRIVATE);
    assertThat(p.problem("http://gpu.internal/v1")).as("still HTTPS only").hasValue(EndpointPolicy.NOT_HTTPS);
  }

  @Test
  void badOrUnknownUrlsAreRefused() {
    var p = policy(Set.of());
    assertThat(p.problem("https://nowhere.example.org/v1")).hasValue(EndpointPolicy.UNKNOWN_HOST);
    assertThat(p.problem("https://user:pass@models.example.org/v1")).hasValue(EndpointPolicy.NOT_A_URL);
    assertThat(p.problem("https:// spaces")).hasValue(EndpointPolicy.NOT_A_URL);
    assertThat(p.problem(null)).isPresent();
  }

  @Test
  void theApprovedListComesFromACommaSeparatedSetting() {
    assertThat(EndpointPolicy.of(" ,gpu.internal, ").problem("https://gpu.internal/v1")).isEmpty();
  }
}

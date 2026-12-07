package org.enrollcheck.core.llm;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * LM-08: where an organization's model connection may point. The base URL must use HTTPS, and a host that is, or
 * resolves to, a loopback, private, link-local, shared (100.64/10) or unique-local address is refused unless the
 * platform admin approved it ({@code ENROLLCHECK_PRIVATE_MODEL_HOSTS}, comma-separated host names). This keeps an
 * organization from pointing EnrollCheck at the platform's own network.
 *
 * <p>Checked when a connection is tested, when it is saved, and each time its client is built. A host whose DNS
 * answer changes between that check and the connection itself is not caught (a known limit).
 */
public final class EndpointPolicy {

  /** The environment variable with the platform-approved private hosts. */
  public static final String APPROVED_PRIVATE_HOSTS = "ENROLLCHECK_PRIVATE_MODEL_HOSTS";

  static final String NOT_HTTPS = "The base URL must start with https://.";
  static final String NOT_A_URL = "The base URL is not a valid URL.";
  static final String UNKNOWN_HOST = "The base URL's host can't be found.";
  static final String PRIVATE = "That address is on a private network. A platform admin must approve it first.";

  private final Set<String> approved;
  private final Function<String, List<InetAddress>> resolver;

  public EndpointPolicy(Set<String> approvedPrivateHosts, Function<String, List<InetAddress>> resolver) {
    this.approved = approvedPrivateHosts.stream().map(h -> h.strip().toLowerCase(Locale.ROOT))
        .filter(h -> !h.isEmpty()).collect(Collectors.toUnmodifiableSet());
    this.resolver = resolver;
  }

  /** With real DNS and the approved hosts from a comma-separated list (null or blank: none). */
  public static EndpointPolicy of(String approvedCsv) {
    Set<String> hosts = approvedCsv == null ? Set.of()
        : Arrays.stream(approvedCsv.split(",")).filter(h -> !h.isBlank()).collect(Collectors.toSet());
    return new EndpointPolicy(hosts, EndpointPolicy::dns);
  }

  /** Empty when {@code baseUrl} may be used; otherwise the plain reason shown to the Org admin. */
  public Optional<String> problem(String baseUrl) {
    URI uri;
    try {
      uri = new URI(baseUrl == null ? "" : baseUrl.strip());
    } catch (java.net.URISyntaxException e) {
      return Optional.of(NOT_A_URL);
    }
    if (!"https".equalsIgnoreCase(uri.getScheme())) {
      return Optional.of(NOT_HTTPS);
    }
    String host = uri.getHost();
    if (host == null || host.isBlank() || uri.getUserInfo() != null) {
      return Optional.of(NOT_A_URL);
    }
    host = host.toLowerCase(Locale.ROOT);
    if (host.startsWith("[") && host.endsWith("]")) {
      host = host.substring(1, host.length() - 1);
    }
    if (approved.contains(host)) {
      return Optional.empty();
    }
    List<InetAddress> addresses = resolver.apply(host);
    if (addresses == null || addresses.isEmpty()) {
      return Optional.of(UNKNOWN_HOST);
    }
    return addresses.stream().anyMatch(EndpointPolicy::internal) ? Optional.of(PRIVATE) : Optional.empty();
  }

  static boolean internal(InetAddress a) {
    if (a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress() || a.isAnyLocalAddress()
        || a.isMulticastAddress()) {
      return true;
    }
    byte[] b = a.getAddress();
    if (a instanceof Inet6Address) {
      // fc00::/7 unique-local.
      if ((b[0] & 0xFE) == 0xFC) {
        return true;
      }
      // IPv6 forms that carry an IPv4 address are judged by that address: IPv4-mapped (::ffff:a.b.c.d),
      // IPv4-compatible (::a.b.c.d), NAT64 (64:ff9b::/96) and 6to4 (2002:aabb:ccdd::/48).
      boolean firstTenZero = Arrays.stream(new int[] {0, 1, 2, 3, 4, 5, 6, 7, 8, 9}).allMatch(i -> b[i] == 0);
      boolean mapped = firstTenZero && (b[10] & 0xFF) == 0xFF && (b[11] & 0xFF) == 0xFF;
      boolean compatible = firstTenZero && b[10] == 0 && b[11] == 0;
      boolean nat64 = (b[0] & 0xFF) == 0x00 && (b[1] & 0xFF) == 0x64 && (b[2] & 0xFF) == 0xFF
          && (b[3] & 0xFF) == 0x9B && Arrays.stream(new int[] {4, 5, 6, 7, 8, 9, 10, 11}).allMatch(i -> b[i] == 0);
      if (mapped || compatible || nat64) {
        return internalV4(Arrays.copyOfRange(b, 12, 16));
      }
      if ((b[0] & 0xFF) == 0x20 && (b[1] & 0xFF) == 0x02) {
        return internalV4(Arrays.copyOfRange(b, 2, 6));
      }
      return false;
    }
    return internalV4(b);
  }

  /** IPv4 ranges InetAddress doesn't flag itself. */
  private static boolean internalV4(byte[] b) {
    try {
      InetAddress v4 = InetAddress.getByAddress(b);
      if (v4.isLoopbackAddress() || v4.isSiteLocalAddress() || v4.isLinkLocalAddress() || v4.isAnyLocalAddress()
          || v4.isMulticastAddress()) {
        return true;
      }
    } catch (UnknownHostException e) {
      return true;
    }
    int first = b[0] & 0xFF;
    int second = b[1] & 0xFF;
    return first == 0                                    // 0.0.0.0/8
        || first == 100 && (second & 0xC0) == 64          // 100.64.0.0/10 shared address space
        || first == 192 && second == 0 && (b[2] & 0xFF) == 0   // 192.0.0.0/24 protocol assignments
        || first == 198 && (second & 0xFE) == 18          // 198.18.0.0/15 benchmarking
        || first >= 240;                                  // 240.0.0.0/4 reserved, and 255.255.255.255
  }

  private static List<InetAddress> dns(String host) {
    try {
      return List.of(InetAddress.getAllByName(host));
    } catch (UnknownHostException e) {
      return List.of();
    }
  }
}

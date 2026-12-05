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
      // fc00::/7 unique-local, and IPv4-mapped addresses checked as IPv4.
      if ((b[0] & 0xFE) == 0xFC) {
        return true;
      }
      boolean mapped = Arrays.stream(new int[] {0, 1, 2, 3, 4, 5, 6, 7, 8, 9}).allMatch(i -> b[i] == 0)
          && (b[10] & 0xFF) == 0xFF && (b[11] & 0xFF) == 0xFF;
      if (mapped) {
        try {
          return internal(InetAddress.getByAddress(Arrays.copyOfRange(b, 12, 16)));
        } catch (UnknownHostException e) {
          return true;
        }
      }
      return false;
    }
    // 100.64.0.0/10 (shared address space) and 0.0.0.0/8.
    return (b[0] & 0xFF) == 100 && (b[1] & 0xC0) == 64 || (b[0] & 0xFF) == 0;
  }

  private static List<InetAddress> dns(String host) {
    try {
      return List.of(InetAddress.getAllByName(host));
    } catch (UnknownHostException e) {
      return List.of();
    }
  }
}

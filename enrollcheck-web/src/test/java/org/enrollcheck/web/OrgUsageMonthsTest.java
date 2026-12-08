package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.enrollcheck.core.model.EventType;
import org.enrollcheck.core.model.TrajectoryEvent;
import org.enrollcheck.core.store.InMemoryOrganizationStore;
import org.enrollcheck.core.store.InMemoryPacketData;
import org.enrollcheck.core.store.InMemoryUserStore;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.Role;
import org.enrollcheck.core.store.UserAccount;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

/**
 * DR-15 with DR-17 (line S, owner decision 6): an Org admin's usage months are calendar months in the organization's
 * zone, "this month" included; the platform admin's view stays in UTC. A month runs from its first day's start in the
 * zone, included, to the next month's start, excluded.
 */
class OrgUsageMonthsTest {

  private final InMemoryPacketData data = new InMemoryPacketData();
  private final InMemoryOrganizationStore orgs =
      new InMemoryOrganizationStore(Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC),
          new InMemoryUserStore());
  private final OrgTime time = new OrgTime(orgs, new TimeSettings("UTC"));

  private UsageController at(String instant) {
    return new UsageController(data, orgs, Clock.fixed(Instant.parse(instant), ZoneOffset.UTC), time);
  }

  private static Principal admin(OrgId org) {
    var u = new SignedInUser(new UserAccount(UUID.randomUUID(), org, "Ada", "ada@example.org", Role.ORG_ADMIN, "x",
        true, Instant.now(), null));
    return UsernamePasswordAuthenticationToken.authenticated(u, null, u.getAuthorities());
  }

  private void reviewAt(OrgId org, String instant) {
    data.append(org, new TrajectoryEvent(UUID.randomUUID().toString(), 1, Instant.parse(instant), "session",
        EventType.SESSION_STARTED, Map.of(), null, null, null));
  }

  private static Map<String, Long> reviews(List<UsageController.MonthView> months) {
    var out = new java.util.LinkedHashMap<String, Long>();
    months.forEach(m -> out.put(m.month(), m.reviews()));
    return out;
  }

  /** 23:30 UTC on Jun 30 is already 1:30 PM on Jul 1 in Kiritimati: July there, June in UTC. */
  @Test
  void anOrganizationsMonthsFollowItsZone() {
    OrgId kiritimati = orgs.create("Kiritimati", "Pacific/Kiritimati").orgId();
    OrgId utc = orgs.create("UTC org", "UTC").orgId();
    reviewAt(kiritimati, "2026-06-30T23:30:00Z");
    reviewAt(utc, "2026-06-30T23:30:00Z");
    var controller = at("2026-07-15T12:00:00Z");

    assertThat(reviews(controller.organization(2, admin(kiritimati)))).containsExactly(Map.entry("2026-07", 1L),
        Map.entry("2026-06", 0L));
    assertThat(reviews(controller.organization(2, admin(utc)))).containsExactly(Map.entry("2026-07", 0L),
        Map.entry("2026-06", 1L));
  }

  /** "This month" is the organization's: at 23:30 UTC on Jun 30 Kiritimati's newest month is already July. */
  @Test
  void thisMonthIsTheOrganizationsMonth() {
    OrgId kiritimati = orgs.create("Kiritimati", "Pacific/Kiritimati").orgId();
    OrgId pagoPago = orgs.create("Pago Pago", "Pacific/Pago_Pago").orgId();
    var controller = at("2026-06-30T23:30:00Z");
    assertThat(controller.organization(1, admin(kiritimati)).get(0).month()).isEqualTo("2026-07");
    assertThat(controller.organization(1, admin(pagoPago)).get(0).month()).isEqualTo("2026-06");
    // Pago Pago is 11 hours behind: at 05:00 UTC on Jul 1 it is still June there.
    assertThat(at("2026-07-01T05:00:00Z").organization(1, admin(pagoPago)).get(0).month()).isEqualTo("2026-06");
  }

  /** The exact edges in New York after the fall DST change: 03:59:59Z is October 31 (EDT), 04:00:00Z is November 1. */
  @Test
  void theMonthEdgeIsMidnightInTheZone() {
    OrgId ny = orgs.create("NY", "America/New_York").orgId();
    reviewAt(ny, "2026-11-01T03:59:59Z");
    reviewAt(ny, "2026-11-01T04:00:00Z");
    reviewAt(ny, "2026-11-01T04:00:01Z");
    assertThat(reviews(at("2026-11-15T12:00:00Z").organization(2, admin(ny))))
        .containsExactly(Map.entry("2026-11", 2L), Map.entry("2026-10", 1L));
  }

  /** The platform admin's month is a UTC month for every organization, whatever its zone. */
  @Test
  void thePlatformViewStaysInUtc() {
    OrgId kiritimati = orgs.create("Kiritimati", "Pacific/Kiritimati").orgId();
    reviewAt(kiritimati, "2026-06-30T23:30:00Z");
    var controller = at("2026-06-30T23:45:00Z");
    var june = controller.platform(null);
    assertThat(june).singleElement().satisfies(u -> {
      assertThat(u.month()).isEqualTo("2026-06");
      assertThat(u.reviews()).isEqualTo(1);
    });
    assertThat(controller.platform("2026-07")).singleElement().satisfies(u -> assertThat(u.reviews()).isZero());
  }
}

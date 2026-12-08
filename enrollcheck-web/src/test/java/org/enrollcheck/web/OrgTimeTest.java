package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import org.enrollcheck.core.approval.ApprovalTiming;
import org.enrollcheck.core.approval.PendingApproval;
import org.enrollcheck.core.model.Action;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.store.InMemoryOrganizationStore;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.OrganizationSettings;
import org.junit.jupiter.api.Test;

/**
 * DR-17 (line S): an organization's zone, its "today", and how the server writes a time. Timers stay fixed durations
 * on instants, whatever the zone does; only the reading of a time changes.
 */
class OrgTimeTest {

  private final InMemoryOrganizationStore orgs =
      new InMemoryOrganizationStore(Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));
  private final OrgTime time = new OrgTime(orgs, new TimeSettings("America/Chicago"));

  private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

  @Test
  void anOrganizationsOwnZoneElseThePlatformDefault() {
    OrgId ny = orgs.create("NY", "America/New_York").orgId();
    OrgId old = orgs.create("Before V10").orgId();
    assertThat(time.zone(ny)).isEqualTo(NEW_YORK);
    assertThat(time.zone(old)).as("no stored zone").isEqualTo(ZoneId.of("America/Chicago"));
    // A zone written by hand that the rule refuses falls back to the default, never to the server's zone.
    orgs.saveSettings(old, "Before V10", new OrganizationSettings(null, null, null, "US/Eastern", null, null));
    assertThat(time.zone(old)).isEqualTo(ZoneId.of("America/Chicago"));
    assertThatThrownBy(() -> time.zone(OrgId.random())).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void theDefaultIsUtcWhenUnsetOrBlank() {
    assertThat(new TimeSettings(null).defaultZone()).isEqualTo("UTC");
    assertThat(new TimeSettings(" ").defaultZone()).isEqualTo("UTC");
    assertThatThrownBy(() -> new TimeSettings("GMT")).hasMessageContaining("ENROLLCHECK_DEFAULT_TIME_ZONE");
  }

  @Test
  void acrossTheDateLineTheSameMomentIsThreeDifferentDays() {
    OrgId kiritimati = orgs.create("Kiritimati", "Pacific/Kiritimati").orgId();
    OrgId pagoPago = orgs.create("Pago Pago", "Pacific/Pago_Pago").orgId();
    OrgId utc = orgs.create("UTC org", "UTC").orgId();
    Instant at = Instant.parse("2026-06-30T10:30:00Z");
    assertThat(time.today(kiritimati, at)).isEqualTo(LocalDate.of(2026, 7, 1));
    assertThat(time.today(utc, at)).isEqualTo(LocalDate.of(2026, 6, 30));
    assertThat(time.today(pagoPago, at)).isEqualTo(LocalDate.of(2026, 6, 29));
  }

  @Test
  void theServerWritesTimesWithSecondsAndTheZonesShortName() {
    assertThat(OrgTime.format(Instant.parse("2026-03-08T07:00:00Z"), NEW_YORK)).isEqualTo("Mar 8, 2026, 3:00:00 AM EDT");
    assertThat(OrgTime.format(Instant.parse("2026-03-08T07:00:00Z"), ZoneId.of("America/Los_Angeles")))
        .isEqualTo("Mar 7, 2026, 11:00:00 PM PST");
    assertThat(OrgTime.format(Instant.parse("2026-12-07T15:04:05Z"), ZoneOffset.UTC))
        .isEqualTo("Dec 7, 2026, 3:04:05 PM Z");
    assertThat(OrgTime.format(Instant.parse("2026-12-07T15:04:05Z"), ZoneId.of("UTC")))
        .isEqualTo("Dec 7, 2026, 3:04:05 PM UTC");
  }

  /** In the fall the hour from 1 to 2 AM happens twice: first in EDT, then in EST. */
  @Test
  void fallBackShowsTheRepeatedHourOnceInEachOffset() {
    assertThat(OrgTime.format(Instant.parse("2026-11-01T05:30:00Z"), NEW_YORK)).isEqualTo("Nov 1, 2026, 1:30:00 AM EDT");
    assertThat(OrgTime.format(Instant.parse("2026-11-01T06:30:00Z"), NEW_YORK)).isEqualTo("Nov 1, 2026, 1:30:00 AM EST");
  }

  /** In the spring 2 AM is skipped: one second after 1:59:59 AM EST is 3:00:00 AM EDT. */
  @Test
  void springForwardSkipsTwoAm() {
    assertThat(OrgTime.format(Instant.parse("2026-03-08T06:59:59Z"), NEW_YORK)).isEqualTo("Mar 8, 2026, 1:59:59 AM EST");
    assertThat(OrgTime.format(Instant.parse("2026-03-08T07:00:00Z"), NEW_YORK)).isEqualTo("Mar 8, 2026, 3:00:00 AM EDT");
  }

  /** Approval timers are durations on instants: a request opened before the DST change escalates after the same time. */
  @Test
  void anEscalationAcrossADstChangeIsStillAFixedDuration() {
    var timing = new ApprovalTiming(Duration.ofHours(1), 1, Duration.ofHours(1));
    var action = new Action("a-1", "reminder_email", "applicant", "Hello", java.util.List.of("f1"),
        ActionStatus.PROPOSED, null);
    Instant opened = Instant.parse("2026-03-08T06:30:00Z");  // 1:30 AM EST
    var row = PendingApproval.open(OrgId.random(), UUID.randomUUID().toString(), "p-1", "library-card", action, opened,
        timing);
    Instant escalates = row.escalatesAt(timing);
    assertThat(Duration.between(opened, escalates)).isEqualTo(Duration.ofHours(2));
    // On the wall clock it reads as three hours later, because 2 AM was skipped.
    assertThat(OrgTime.format(escalates, NEW_YORK)).isEqualTo("Mar 8, 2026, 4:30:00 AM EDT");
  }
}

package org.enrollcheck.core.requirements;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.core.testkit.ChecksPlugin.doc;
import static org.enrollcheck.core.testkit.ChecksPlugin.facts;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.enrollcheck.api.model.FindingType;
import org.enrollcheck.core.testkit.ChecksPlugin;
import org.junit.jupiter.api.Test;

/**
 * DR-17 (line S): the rule engine has no time zone; it judges against the packet's as-of date (FR-03). The web app
 * makes that date in the organization's zone, and this is why it matters: the same moment is a different day in New
 * York and in UTC, and a document that is still valid on the organization's day must not be reported expired.
 */
class AsOfZoneBoundaryTest {

  private final ChecksPlugin plugin = new ChecksPlugin();

  /** 10 PM on Mar 7 in New York (EST), already Mar 8 in UTC. */
  private static final Instant SUBMITTED = Instant.parse("2026-03-08T03:00:00Z");

  private RuleResult expiryAsOf(ZoneId zone) {
    LocalDate asOf = LocalDate.ofInstant(SUBMITTED, zone);
    var packet = ChecksPlugin.packet("p").asOf(asOf).document("d1", "form", "Issued 2025-03-07").build();
    // 12 months of validity: valid until 2026-03-07.
    return plugin.run(facts(packet, doc("d1", "form", "issueDate", "2025-03-07")), "FC-EXP:expiry");
  }

  @Test
  void onTheOrganizationsLastValidDayTheDocumentIsNotExpired() {
    assertThat(LocalDate.ofInstant(SUBMITTED, ZoneId.of("America/New_York"))).isEqualTo(LocalDate.of(2026, 3, 7));
    var r = expiryAsOf(ZoneId.of("America/New_York"));
    assertThat(r.outcome()).isEqualTo(RuleOutcome.PASS);
    assertThat(r.findings()).isEmpty();
  }

  @Test
  void theSameMomentAsOfUtcIsADayLaterAndExpired() {
    var r = expiryAsOf(ZoneOffset.UTC);
    assertThat(r.outcome()).isEqualTo(RuleOutcome.FAIL);
    assertThat(r.findings()).singleElement().satisfies(f -> {
      assertThat(f.type()).isEqualTo(FindingType.EXPIRED);
      assertThat(f.description()).contains("valid until 2026-03-07").contains("as of 2026-03-08");
    });
  }
}

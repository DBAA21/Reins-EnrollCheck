package org.enrollcheck.web;

import java.security.Principal;
import java.time.Clock;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import org.enrollcheck.core.store.OrganizationStore;
import org.enrollcheck.core.store.UsageStore;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * DR-15: usage counts. An Org admin sees their own organization's last months, as calendar months in the
 * organization's time zone (DR-17, line S); a platform admin sees one month for every organization, as counts only
 * (TI-07), in UTC. Reviews are review sessions started (failed ones and re-runs included), LLM calls are model
 * responses, with their tokens. Reviews run from the CLI are not
 * in the audit store and are not counted.
 */
@RestController
public class UsageController {

  /** One month of one organization's usage. */
  public record MonthView(String month, long reviews, long llmCalls, long inputTokens, long outputTokens) {}

  /** One organization's usage in a month, for the platform admin: its name and counts, nothing else. */
  public record OrganizationUsage(String orgId, String name, String month, long reviews, long llmCalls,
      long inputTokens, long outputTokens) {}

  static final int MAX_MONTHS = 24;

  private final UsageStore usage;
  private final OrganizationStore orgs;
  private final Clock clock;
  private final OrgTime time;

  public UsageController(UsageStore usage, OrganizationStore orgs, Clock clock, OrgTime time) {
    this.time = time;
    this.usage = usage;
    this.orgs = orgs;
    this.clock = clock;
  }

  /** The signed-in Org admin's organization, the last {@code months} months (this one included), newest first. */
  @GetMapping("/api/admin/usage")
  public List<MonthView> organization(@RequestParam(name = "months", defaultValue = "6") int months,
      Principal principal) {
    if (months < 1 || months > MAX_MONTHS) {
      throw new InvalidInputException(List.of("Choose between 1 and " + MAX_MONTHS + " months."));
    }
    var orgId = CurrentOrg.of(principal);
    // DR-17: the organization's calendar months, in its zone ("this month" too).
    java.time.ZoneId zone = time.zone(orgId);
    YearMonth now = YearMonth.from(clock.instant().atZone(zone));
    YearMonth from = now.minusMonths(months - 1L);
    var found = usage.monthly(orgId, from, now, zone);
    List<MonthView> out = new ArrayList<>();
    for (YearMonth m = now; !m.isBefore(from); m = m.minusMonths(1)) {
      YearMonth month = m;
      var u = found.stream().filter(x -> x.month().equals(month)).findFirst()
          .orElse(UsageStore.MonthUsage.none(month));
      out.add(new MonthView(month.toString(), u.reviews(), u.llmCalls(), u.inputTokens(), u.outputTokens()));
    }
    return out;
  }

  /**
   * Every organization's usage in {@code month} (YYYY-MM, a UTC calendar month, whatever each organization's zone; this
   * month by default). Platform admins only.
   */
  @GetMapping("/api/platform/usage")
  public List<OrganizationUsage> platform(@RequestParam(name = "month", required = false) String month) {
    YearMonth m;
    try {
      m = month == null || month.isBlank() ? YearMonth.now(clock.withZone(ZoneOffset.UTC)) : YearMonth.parse(month);
    } catch (DateTimeParseException e) {
      throw new InvalidInputException(List.of("Give the month as YYYY-MM."));
    }
    var byOrg = usage.byOrganization(m);
    return orgs.all().stream().map(o -> {
      var u = byOrg.getOrDefault(o.orgId(), UsageStore.MonthUsage.none(m));
      return new OrganizationUsage(o.orgId().toString(), o.name(), m.toString(), u.reviews(), u.llmCalls(),
          u.inputTokens(), u.outputTokens());
    }).toList();
  }
}

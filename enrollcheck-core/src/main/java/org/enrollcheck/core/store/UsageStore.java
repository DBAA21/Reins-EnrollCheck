package org.enrollcheck.core.store;

import java.time.YearMonth;
import java.util.List;
import java.util.Map;

/**
 * DR-15: usage counted from the audit log, per organization and calendar month (UTC): reviews are SESSION_STARTED
 * events (failed reviews and re-runs included), LLM calls are LLM_RESPONSE events, with their token sums. Counts only,
 * never contents (TI-07). Reviews run from the CLI write their own files, not the audit store, and are not counted.
 */
public interface UsageStore {

  record MonthUsage(YearMonth month, long reviews, long llmCalls, long inputTokens, long outputTokens) {
    public static MonthUsage none(YearMonth month) {
      return new MonthUsage(month, 0, 0, 0, 0);
    }
  }

  /** The organization's months from {@code from} to {@code to} (both included) that have any usage. */
  List<MonthUsage> monthly(OrgId orgId, YearMonth from, YearMonth to);

  /** Every organization's usage in one month (the platform admin's view); organizations without usage are absent. */
  Map<OrgId, MonthUsage> byOrganization(YearMonth month);
}

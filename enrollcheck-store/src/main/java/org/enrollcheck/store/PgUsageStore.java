package org.enrollcheck.store;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.UsageStore;

/**
 * DR-15 on PostgreSQL: UTC months from the org_usage_monthly view (V9); months in an organization's zone (DR-17) from
 * the audit log directly, with boundaries computed in Java.
 */
public final class PgUsageStore implements UsageStore {

  private final Jdbc jdbc;

  public PgUsageStore(DataSource ds) {
    this.jdbc = new Jdbc(ds);
  }

  /**
   * DR-17: months in {@code zone}. The month boundaries are computed here (ZonedDateTime, so DST is handled by Java),
   * sent as two timestamptz arrays, and the audit events counted in each [start, next start) range in one query on the
   * (org_id, occurred_at) index. No zone name reaches SQL.
   */
  @Override
  public List<MonthUsage> monthly(OrgId orgId, YearMonth from, YearMonth to, java.time.ZoneId zone) {
    List<YearMonth> months = new java.util.ArrayList<>();
    for (YearMonth m = from; !m.isAfter(to); m = m.plusMonths(1)) {
      months.add(m);
    }
    if (months.isEmpty()) {
      return List.of();
    }
    // ISO-8601 UTC instants as text ("2026-11-01T04:00:00Z"), cast to timestamptz in SQL: a java.sql.Timestamp in an
    // array would be written in the JVM's zone without an offset, and read in the session's zone.
    String[] starts = new String[months.size()];
    String[] ends = new String[months.size()];
    for (int i = 0; i < months.size(); i++) {
      starts[i] = months.get(i).atDay(1).atStartOfDay(zone).toInstant().toString();
      ends[i] = months.get(i).plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toString();
    }
    return jdbc.query("""
        select m.n,
               count(*) filter (where e.event_type = 'SESSION_STARTED') as reviews,
               count(*) filter (where e.event_type = 'LLM_RESPONSE') as llm_calls,
               coalesce(sum(e.input_tokens) filter (where e.event_type = 'LLM_RESPONSE'), 0) as input_tokens,
               coalesce(sum(e.output_tokens) filter (where e.event_type = 'LLM_RESPONSE'), 0) as output_tokens
        from unnest(?::timestamptz[], ?::timestamptz[]) with ordinality as m(lo, hi, n)
        join audit_events e on e.org_id = ? and e.occurred_at >= m.lo and e.occurred_at < m.hi
          and e.event_type in ('SESSION_STARTED', 'LLM_RESPONSE')
        group by m.n
        order by m.n
        """, ps -> {
          ps.setArray(1, ps.getConnection().createArrayOf("text", starts));
          ps.setArray(2, ps.getConnection().createArrayOf("text", ends));
          ps.setObject(3, orgId.value());
        }, rs -> new MonthUsage(months.get(rs.getInt("n") - 1), rs.getLong("reviews"), rs.getLong("llm_calls"),
            rs.getLong("input_tokens"), rs.getLong("output_tokens")));
  }

  /** In UTC, from the org_usage_monthly view (V9). */
  @Override
  public List<MonthUsage> monthly(OrgId orgId, YearMonth from, YearMonth to) {
    return jdbc.query("select * from org_usage_monthly where org_id = ? and month >= ? and month <= ? order by month",
        ps -> {
          ps.setObject(1, orgId.value());
          ps.setDate(2, Date.valueOf(from.atDay(1)));
          ps.setDate(3, Date.valueOf(to.atDay(1)));
        }, PgUsageStore::usage);
  }

  @Override
  public Map<OrgId, MonthUsage> byOrganization(YearMonth month) {
    Map<OrgId, MonthUsage> out = new LinkedHashMap<>();
    jdbc.query("select * from org_usage_monthly where month = ?", ps -> ps.setDate(1, Date.valueOf(month.atDay(1))),
        rs -> {
          out.put(new OrgId(rs.getObject("org_id", UUID.class)), usage(rs));
          return null;
        });
    return out;
  }

  private static MonthUsage usage(ResultSet rs) throws SQLException {
    return new MonthUsage(YearMonth.from(rs.getDate("month").toLocalDate()), rs.getLong("reviews"),
        rs.getLong("llm_calls"), rs.getLong("input_tokens"), rs.getLong("output_tokens"));
  }
}

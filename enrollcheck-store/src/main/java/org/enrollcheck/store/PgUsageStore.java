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

/** DR-15 on PostgreSQL: reads the org_usage_monthly view (V7). */
public final class PgUsageStore implements UsageStore {

  private final Jdbc jdbc;

  public PgUsageStore(DataSource ds) {
    this.jdbc = new Jdbc(ds);
  }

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

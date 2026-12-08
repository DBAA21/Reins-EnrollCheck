package org.enrollcheck.store;

import com.fasterxml.jackson.core.type.TypeReference;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.enrollcheck.core.offboarding.OffboardingJob;
import org.enrollcheck.core.offboarding.OffboardingStore;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.UsageStore;
import org.enrollcheck.core.util.Json;

/**
 * {@link OffboardingStore} on PostgreSQL (V12: {@code organizations.lifecycle}, {@code org_offboardings} and the
 * {@code delete_organization_data} function). A claim takes one row with {@code FOR UPDATE SKIP LOCKED} and a fresh
 * token; every job write applies only under that token while RUNNING. The data itself is deleted only by the function
 * (the app role has no DELETE grant on the insert-only tables, DS-02).
 */
public final class PgOffboardingStore implements OffboardingStore {

  /**
   * The one table that keeps a deleted organization's id on purpose: the deletion's own record (DECISIONS "Line O").
   */
  public static final String RECORD_TABLE = "org_offboardings";

  private static final String COLUMNS = "id, org_id, requested_by, requested_at, state, step, attempts, claim_token, "
      + "updated_at, finished_at, last_error, counts, usage";

  private final Jdbc jdbc;

  public PgOffboardingStore(DataSource ds) {
    this.jdbc = new Jdbc(ds);
  }

  /** Through request_organization_deletion (V12): the app role can't set the lifecycle or insert a job itself. */
  @Override
  public OffboardingJob request(OrgId orgId, UUID requestedBy, Instant now) {
    UUID id = UUID.randomUUID();
    boolean done;
    try {
      done = jdbc.queryOne("select request_organization_deletion(?, ?, ?, ?)", ps -> {
        ps.setObject(1, orgId.value());
        ps.setObject(2, requestedBy);
        ps.setObject(3, id);
        ps.setTimestamp(4, Jdbc.ts(now));
      }, rs -> rs.getBoolean(1)).orElse(false);
    } catch (org.enrollcheck.core.store.StoreUnavailableException e) {
      if (String.valueOf(e.getCause() == null ? null : e.getCause().getMessage())
          .contains("only an active platform admin")) {
        throw new NotAllowedException();
      }
      throw e;
    }
    if (!done) {
      throw new NotActiveException();
    }
    return job(id).orElseThrow();
  }

  @Override
  public Optional<OffboardingJob> job(UUID jobId) {
    return jdbc.queryOne("select " + COLUMNS + " from org_offboardings where id = ?", ps -> ps.setObject(1, jobId),
        PgOffboardingStore::row);
  }

  @Override
  public List<OffboardingJob> jobs() {
    return jdbc.query("select " + COLUMNS + " from org_offboardings order by requested_at desc, id", ps -> { },
        PgOffboardingStore::row);
  }

  @Override
  public boolean retry(UUID jobId, Instant now) {
    // A job that failed at VERIFY or SETTLE goes back to DATABASE, which deletes whatever VERIFY found.
    return jdbc.update("update org_offboardings set state = 'QUEUED', attempts = 0, not_before = null, "
        + "claim_token = null, updated_at = ?, "
        + "step = case when step in ('VERIFY', 'SETTLE') then 'DATABASE' else step end "
        + "where id = ? and state = 'FAILED'", ps -> {
          ps.setTimestamp(1, Jdbc.ts(now));
          ps.setObject(2, jobId);
        }) == 1;
  }

  private static final String CLAIM = """
      with next as (
        select id from org_offboardings
        where (state = 'QUEUED' and (not_before is null or not_before <= ?))
           or (state = 'RUNNING' and claimed_at < ?)
        order by requested_at, id
        limit 1
        for update skip locked)
      update org_offboardings j set state = 'RUNNING', claim_token = ?, claimed_at = ?, not_before = null,
        updated_at = ?
      from next where j.id = next.id
      returning j.id
      """;

  @Override
  public Optional<OffboardingJob> claim(Instant now, Duration staleAfter) {
    UUID token = UUID.randomUUID();
    return jdbc.queryOne(CLAIM, ps -> {
      ps.setTimestamp(1, Jdbc.ts(now));
      ps.setTimestamp(2, Jdbc.ts(now.minus(staleAfter)));
      ps.setObject(3, token);
      ps.setTimestamp(4, Jdbc.ts(now));
      ps.setTimestamp(5, Jdbc.ts(now));
    }, rs -> rs.getObject(1, UUID.class)).flatMap(this::job);
  }

  @Override
  public boolean advance(UUID jobId, UUID token, OffboardingJob.Step next, Map<String, Long> counts, Instant now) {
    boolean done = next == OffboardingJob.Step.DONE;
    return jdbc.update("update org_offboardings set step = ?, state = ?, attempts = 0, counts = counts || ?::jsonb, "
        + "claim_token = case when ? then null else claim_token end, claimed_at = ?, updated_at = ?, "
        + "finished_at = case when ? then ? else finished_at end, "
        + "last_error = case when ? then null else last_error end "
        + "where id = ? and claim_token = ? and state = 'RUNNING'", ps -> {
          ps.setString(1, next.name());
          ps.setString(2, done ? "DONE" : "RUNNING");
          ps.setString(3, json(counts));
          ps.setBoolean(4, done);
          ps.setTimestamp(5, Jdbc.ts(now));
          ps.setTimestamp(6, Jdbc.ts(now));
          ps.setBoolean(7, done);
          ps.setTimestamp(8, Jdbc.ts(now));
          ps.setBoolean(9, done);
          ps.setObject(10, jobId);
          ps.setObject(11, token);
        }) == 1;
  }

  @Override
  public boolean park(UUID jobId, UUID token, OffboardingJob.Step next, Map<String, Long> counts, Instant notBefore,
      Instant now) {
    return jdbc.update("update org_offboardings set state = 'QUEUED', step = ?, attempts = 0, claim_token = null, "
        + "counts = counts || ?::jsonb, not_before = ?, updated_at = ? "
        + "where id = ? and claim_token = ? and state = 'RUNNING'", ps -> {
          ps.setString(1, next.name());
          ps.setString(2, json(counts));
          ps.setTimestamp(3, Jdbc.ts(notBefore));
          ps.setTimestamp(4, Jdbc.ts(now));
          ps.setObject(5, jobId);
          ps.setObject(6, token);
        }) == 1;
  }

  @Override
  public boolean requeue(UUID jobId, UUID token, String error, Instant notBefore, Instant now) {
    return jdbc.update("update org_offboardings set state = 'QUEUED', attempts = attempts + 1, claim_token = null, "
        + "not_before = ?, last_error = ?, updated_at = ? where id = ? and claim_token = ? and state = 'RUNNING'",
        ps -> {
          ps.setTimestamp(1, Jdbc.ts(notBefore));
          ps.setString(2, error);
          ps.setTimestamp(3, Jdbc.ts(now));
          ps.setObject(4, jobId);
          ps.setObject(5, token);
        }) == 1;
  }

  @Override
  public boolean fail(UUID jobId, UUID token, String error, Instant now) {
    return jdbc.update("update org_offboardings set state = 'FAILED', attempts = attempts + 1, claim_token = null, "
        + "last_error = ?, updated_at = ? where id = ? and claim_token = ? and state = 'RUNNING'", ps -> {
          ps.setString(1, error);
          ps.setTimestamp(2, Jdbc.ts(now));
          ps.setObject(3, jobId);
          ps.setObject(4, token);
        }) == 1;
  }

  @Override
  public List<String> accountEmails(OrgId orgId) {
    return jdbc.query("select email from users where org_id = ? order by email", ps -> ps.setObject(1, orgId.value()),
        rs -> rs.getString(1));
  }

  @Override
  public Map<String, Long> deleteOrganizationData(OrgId orgId, UUID jobId, UUID token, List<String> accountKeys) {
    return jdbc.queryOne("select delete_organization_data(?, ?, ?, ?)::text", ps -> {
      ps.setObject(1, orgId.value());
      ps.setObject(2, jobId);
      ps.setObject(3, token);
      ps.setArray(4, ps.getConnection().createArrayOf("text", accountKeys.toArray()));
    }, rs -> counts(rs.getString(1))).orElse(Map.of());
  }

  @Override
  public long liveIndexingClaims(OrgId orgId, Instant since) {
    return jdbc.queryOne("select count(*) from policy_documents where org_id = ? and status in ('INDEXING', "
        + "'REMOVING') and claim_token is not null and claimed_at >= ?", ps -> {
          ps.setObject(1, orgId.value());
          ps.setTimestamp(2, Jdbc.ts(since));
        }, rs -> rs.getLong(1)).orElse(0L);
  }

  /**
   * Catalog-driven: every base table with an {@code org_id} column (except the deletion record) is counted, so a table
   * added later is checked without a change here; plus the organization's own row.
   */
  @Override
  public Map<String, Long> leftovers(OrgId orgId) {
    List<String> tables = orgTables();
    return jdbc.withRetry(c -> {
      Map<String, Long> out = new LinkedHashMap<>();
      try (PreparedStatement ps = c.prepareStatement("select count(*) from organizations where id = ?")) {
        ps.setObject(1, orgId.value());
        put(out, "organizations", ps);
      }
      for (String t : tables) {
        // The table name comes from the catalog, quoted as an identifier; the id is a parameter.
        try (PreparedStatement ps = c.prepareStatement("select count(*) from " + PgDatabase.quoteIdent(t)
            + " where org_id = ?")) {
          ps.setObject(1, orgId.value());
          put(out, t, ps);
        }
      }
      return out;
    });
  }

  /** The base tables of the schema with an {@code org_id} column, except the deletion record. */
  public List<String> orgTables() {
    return jdbc.query("""
        select c.table_name from information_schema.columns c
        join information_schema.tables t on t.table_schema = c.table_schema and t.table_name = c.table_name
        where c.table_schema = current_schema() and c.column_name = 'org_id' and t.table_type = 'BASE TABLE'
          and c.table_name <> ?
        order by c.table_name
        """, ps -> ps.setString(1, RECORD_TABLE), rs -> rs.getString(1));
  }

  private static void put(Map<String, Long> out, String table, PreparedStatement ps) throws SQLException {
    try (ResultSet rs = ps.executeQuery()) {
      rs.next();
      long n = rs.getLong(1);
      if (n > 0) {
        out.put(table, n);
      }
    }
  }

  private static String json(Map<String, Long> counts) throws SQLException {
    try {
      return Json.mapper().writeValueAsString(counts);
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new SQLException("unwritable counts", e);
    }
  }

  private static Map<String, Long> counts(String json) {
    if (json == null) {
      return Map.of();
    }
    try {
      return Json.mapper().readValue(json, new TypeReference<LinkedHashMap<String, Long>>() { });
    } catch (java.io.IOException e) {
      throw new IllegalStateException("unreadable counts", e);
    }
  }

  private static OffboardingJob row(ResultSet rs) throws SQLException {
    List<UsageStore.MonthUsage> usage = new ArrayList<>();
    try {
      for (var m : Json.mapper().readTree(rs.getString("usage"))) {
        usage.add(new UsageStore.MonthUsage(YearMonth.parse(m.get("month").asText()), m.get("reviews").asLong(),
            m.get("llmCalls").asLong(), m.get("inputTokens").asLong(), m.get("outputTokens").asLong()));
      }
    } catch (java.io.IOException e) {
      throw new SQLException("unreadable usage", e);
    }
    return new OffboardingJob(rs.getObject("id", UUID.class), new OrgId(rs.getObject("org_id", UUID.class)),
        rs.getObject("requested_by", UUID.class), Jdbc.instant(rs, "requested_at"),
        OffboardingJob.State.valueOf(rs.getString("state")), OffboardingJob.Step.valueOf(rs.getString("step")),
        rs.getInt("attempts"), rs.getObject("claim_token", UUID.class), Jdbc.instant(rs, "updated_at"),
        Jdbc.instant(rs, "finished_at"), rs.getString("last_error"), counts(rs.getString("counts")), usage);
  }
}

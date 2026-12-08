package org.enrollcheck.store;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.enrollcheck.api.Passage;
import org.enrollcheck.core.store.PolicyDocument;
import org.enrollcheck.core.store.PolicyJobs;

/**
 * The policy indexing queue on PostgreSQL (V7), across organizations: for the PolicyIndexer only (review finding 11).
 * A claim takes one row with {@code FOR UPDATE SKIP LOCKED}, so two indexers never claim the same job, and gives it
 * a fresh token. Every record applies only under that token and the claimed status, in one transaction.
 */
public final class PgPolicyJobs implements PolicyJobs {

  private final Jdbc jdbc;

  public PgPolicyJobs(DataSource ds) {
    this.jdbc = new Jdbc(ds);
  }

  private static final String CLAIM = """
      with next as (
        select id from policy_documents
        where ((status = 'QUEUED' and (not_before is null or not_before <= ?))
           or (status = 'INDEXING' and claimed_at < ?)
           or (status = 'REMOVING' and (claimed_at is null or claimed_at < ?)
               and (not_before is null or not_before <= ?)))
          -- DR-16: nothing is indexed or removed for an organization that is being deleted.
          and exists (select 1 from organizations o where o.id = policy_documents.org_id and o.lifecycle = 'ACTIVE')
        order by uploaded_at, id
        limit 1
        for update skip locked)
      update policy_documents d set
        status = case when d.status = 'REMOVING' then 'REMOVING' else 'INDEXING' end,
        attempts = case when d.status = 'REMOVING' then d.attempts else d.attempts + 1 end,
        passage_count = case when d.status = 'REMOVING' then d.passage_count else null end,
        claim_token = ?, claimed_at = ?, not_before = case when d.status = 'REMOVING' then d.not_before else null end
      from next where d.id = next.id
      returning d.*
      """;

  @Override
  public Optional<Job> claim(Instant now, Duration staleAfter) {
    UUID token = UUID.randomUUID();
    Instant stale = now.minus(staleAfter);
    return jdbc.queryOne(CLAIM, ps -> {
      ps.setTimestamp(1, Jdbc.ts(now));
      ps.setTimestamp(2, Jdbc.ts(stale));
      ps.setTimestamp(3, Jdbc.ts(stale));
      ps.setTimestamp(4, Jdbc.ts(now));
      ps.setObject(5, token);
      ps.setTimestamp(6, Jdbc.ts(now));
    }, PgPolicyStore::document).map(d -> new Job(
        d.status() == PolicyDocument.Status.REMOVING ? Kind.REMOVE : Kind.INDEX, d, token));
  }

  @Override
  public boolean recordReady(UUID documentId, UUID token, List<Passage> passages, Instant now) {
    return inTransaction(c -> {
      UUID org;
      try (PreparedStatement ps = c.prepareStatement("update policy_documents set status = 'READY', "
          + "claim_token = null, finished_at = ?, passage_count = ?, error = null "
          + "where id = ? and claim_token = ? and status = 'INDEXING' returning org_id")) {
        ps.setTimestamp(1, Jdbc.ts(now));
        ps.setInt(2, passages.size());
        ps.setObject(3, documentId);
        ps.setObject(4, token);
        try (var rs = ps.executeQuery()) {
          if (!rs.next()) {
            return false; // stale token, or REMOVING won
          }
          org = rs.getObject(1, UUID.class);
        }
      }
      try (PreparedStatement del = c.prepareStatement("delete from policy_passages where org_id = ? and document_id = ?")) {
        del.setObject(1, org);
        del.setObject(2, documentId);
        del.executeUpdate();
      }
      try (PreparedStatement ins = c.prepareStatement("insert into policy_passages (id, org_id, document_id, seq, "
          + "chunk_id, section, text, source) values (?, ?, ?, ?, ?, ?, ?, ?)")) {
        int seq = 0;
        for (Passage p : passages) {
          ins.setObject(1, UUID.randomUUID());
          ins.setObject(2, org);
          ins.setObject(3, documentId);
          ins.setInt(4, seq++);
          ins.setString(5, p.chunkId());
          ins.setString(6, p.section());
          ins.setString(7, p.text());
          ins.setString(8, p.source());
          ins.addBatch();
        }
        ins.executeBatch();
      }
      return true;
    });
  }

  @Override
  public boolean recordFailed(UUID documentId, UUID token, String error, Instant now) {
    return jdbc.update("update policy_documents set status = 'FAILED', claim_token = null, finished_at = ?, "
        + "error = ? where id = ? and claim_token = ? and status = 'INDEXING'", ps -> {
          ps.setTimestamp(1, Jdbc.ts(now));
          ps.setString(2, error);
          ps.setObject(3, documentId);
          ps.setObject(4, token);
        }) == 1;
  }

  @Override
  public boolean requeue(UUID documentId, UUID token, String error, Instant notBefore) {
    return jdbc.update("update policy_documents set "
        + "status = case when status = 'INDEXING' then 'QUEUED' else status end, "
        + "claim_token = null, claimed_at = null, not_before = ?, error = ? "
        + "where id = ? and claim_token = ? and status in ('INDEXING', 'REMOVING')", ps -> {
          ps.setTimestamp(1, Jdbc.ts(notBefore));
          ps.setString(2, error);
          ps.setObject(3, documentId);
          ps.setObject(4, token);
        }) == 1;
  }

  @Override
  public boolean recordRemoved(UUID documentId, UUID token, Instant now) {
    return inTransaction(c -> {
      UUID org;
      try (PreparedStatement ps = c.prepareStatement("update policy_documents set status = 'REMOVED', "
          + "claim_token = null, finished_at = ?, passage_count = 0, error = null "
          + "where id = ? and claim_token = ? and status = 'REMOVING' returning org_id")) {
        ps.setTimestamp(1, Jdbc.ts(now));
        ps.setObject(2, documentId);
        ps.setObject(3, token);
        try (var rs = ps.executeQuery()) {
          if (!rs.next()) {
            return false;
          }
          org = rs.getObject(1, UUID.class);
        }
      }
      try (PreparedStatement del = c.prepareStatement("delete from policy_passages where org_id = ? and document_id = ?")) {
        del.setObject(1, org);
        del.setObject(2, documentId);
        del.executeUpdate();
      }
      return true;
    });
  }

  private boolean inTransaction(Jdbc.Work<Boolean> work) {
    return jdbc.withRetry(c -> {
      boolean auto = c.getAutoCommit();
      c.setAutoCommit(false);
      try {
        boolean applied = work.run(c);
        if (applied) {
          c.commit();
        } else {
          c.rollback();
        }
        return applied;
      } catch (SQLException | RuntimeException e) {
        c.rollback();
        throw e;
      } finally {
        c.setAutoCommit(auto);
      }
    });
  }
}

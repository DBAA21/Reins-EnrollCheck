package org.enrollcheck.store;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import javax.sql.DataSource;
import org.enrollcheck.api.Passage;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.PolicyDocument;
import org.enrollcheck.core.store.PolicyPassage;
import org.enrollcheck.core.store.PolicyStore;
import org.enrollcheck.core.store.RequirementOverride;

/**
 * An organization's policy documents and passages on PostgreSQL (V7). Every statement filters by {@code org_id}
 * (TI-01). The indexer's cross-organization queue is {@link PgPolicyJobs}, a separate class controllers never get.
 */
public final class PgPolicyStore implements PolicyStore {

  private final Jdbc jdbc;
  private final Clock clock;

  public PgPolicyStore(DataSource ds) {
    this(ds, Clock.systemUTC());
  }

  public PgPolicyStore(DataSource ds, Clock clock) {
    this.jdbc = new Jdbc(ds);
    this.clock = clock;
  }

  @Override
  public void add(PolicyDocument d) {
    jdbc.update("insert into policy_documents (id, org_id, plugin_id, file_name, file_key, size_bytes, uploaded_at, "
        + "uploaded_by, status, attempts) values (?, ?, ?, ?, ?, ?, ?, ?, ?, 0)", ps -> {
          ps.setObject(1, d.id());
          ps.setObject(2, d.orgId().value());
          ps.setString(3, d.pluginId());
          ps.setString(4, d.fileName());
          ps.setString(5, d.fileKey());
          ps.setLong(6, d.sizeBytes());
          ps.setTimestamp(7, Jdbc.ts(d.uploadedAt()));
          ps.setString(8, d.uploadedBy());
          ps.setString(9, PolicyDocument.Status.QUEUED.name());
        });
  }

  @Override
  public List<PolicyDocument> list(OrgId orgId) {
    return jdbc.query("select * from policy_documents where org_id = ? and status not in ('REMOVING', 'REMOVED') "
        + "order by uploaded_at desc, id", ps -> ps.setObject(1, orgId.value()), PgPolicyStore::document);
  }

  @Override
  public Optional<PolicyDocument> find(OrgId orgId, UUID documentId) {
    return jdbc.queryOne("select * from policy_documents where org_id = ? and id = ?", ps -> {
      ps.setObject(1, orgId.value());
      ps.setObject(2, documentId);
    }, PgPolicyStore::document);
  }

  @Override
  public boolean requestRemoval(OrgId orgId, UUID documentId) {
    return requestRemoval(orgId, documentId, o -> false) instanceof Removal.Removed;
  }

  /**
   * One transaction, in separate statements (review M4): the document row FOR UPDATE (a requirement change being saved
   * holds it FOR SHARE, so this waits for it, and the citing changes are read after it committed), the active changes
   * citing it, then either the refusal or the retirement of the superseded ones and REMOVING.
   */
  @Override
  public Removal requestRemoval(OrgId orgId, UUID documentId, Predicate<RequirementOverride> superseded) {
    return jdbc.withRetry(c -> Pg.inTransaction(c, conn -> {
      try (PreparedStatement ps = conn.prepareStatement("select id from policy_documents where org_id = ? and id = ? "
          + "and status not in ('REMOVING', 'REMOVED') for update")) {
        ps.setObject(1, orgId.value());
        ps.setObject(2, documentId);
        try (ResultSet rs = ps.executeQuery()) {
          if (!rs.next()) {
            return new Removal.NotFound();
          }
        }
      }
      List<RequirementOverride> citing = new ArrayList<>();
      try (PreparedStatement ps = conn.prepareStatement("select * from requirement_overrides where org_id = ? "
          + "and policy_document_id = ? and removed_at is null order by created_at, id for update")) {
        ps.setObject(1, orgId.value());
        ps.setObject(2, documentId);
        try (ResultSet rs = ps.executeQuery()) {
          while (rs.next()) {
            citing.add(PgRequirementStore.row(rs));
          }
        }
      }
      List<RequirementOverride> blocking = citing.stream().filter(o -> !superseded.test(o)).toList();
      if (!blocking.isEmpty()) {
        return new Removal.Cited(blocking);
      }
      var retired = PgRequirementStore.retire(conn, citing, clock);
      // REMOVING wins: clearing the claim fences off a running indexing attempt.
      try (PreparedStatement ps = conn.prepareStatement("update policy_documents set status = 'REMOVING', "
          + "claim_token = null, claimed_at = null, not_before = null, error = null where org_id = ? and id = ?")) {
        ps.setObject(1, orgId.value());
        ps.setObject(2, documentId);
        ps.executeUpdate();
      }
      return new Removal.Removed(retired);
    }));
  }

  @Override
  public List<PolicyPassage> readyPassages(OrgId orgId, String pluginId) {
    return jdbc.query("select p.document_id, d.plugin_id, d.file_name, p.chunk_id, p.section, p.text, p.source "
        + "from policy_passages p join policy_documents d on d.org_id = p.org_id and d.id = p.document_id "
        + "where p.org_id = ? and d.plugin_id = ? and d.status = 'READY' "
        + "order by d.uploaded_at, d.id, p.seq", ps -> {
          ps.setObject(1, orgId.value());
          ps.setString(2, pluginId);
        }, rs -> new PolicyPassage(rs.getObject("document_id", UUID.class), rs.getString("plugin_id"),
            rs.getString("file_name"), new Passage(rs.getString("chunk_id"), rs.getString("section"),
                rs.getString("text"), rs.getString("source"))));
  }

  static PolicyDocument document(ResultSet rs) throws SQLException {
    int count = rs.getInt("passage_count");
    Integer passageCount = rs.wasNull() ? null : count;
    return new PolicyDocument(rs.getObject("id", UUID.class), new OrgId(rs.getObject("org_id", UUID.class)),
        rs.getString("plugin_id"), rs.getString("file_name"), rs.getString("file_key"), rs.getLong("size_bytes"),
        Jdbc.instant(rs, "uploaded_at"), rs.getString("uploaded_by"),
        PolicyDocument.Status.valueOf(rs.getString("status")), rs.getInt("attempts"),
        rs.getObject("claim_token", UUID.class), Jdbc.instant(rs, "claimed_at"), Jdbc.instant(rs, "not_before"),
        Jdbc.instant(rs, "finished_at"), passageCount, rs.getString("error"));
  }
}

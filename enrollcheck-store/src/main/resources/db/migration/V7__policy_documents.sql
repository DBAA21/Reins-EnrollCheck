-- KL-01, KL-02, DR-12, TI-01: an organization's policy documents, their indexing state and their passages.
-- The file lives in the FileStore (DS-07) under file_key; the search chunks in Neo4j (:PolicyChunk). The rows here are
-- the record of truth. A removed document stays as a REMOVED tombstone row (no passages, chunks or file) until
-- offboarding (DR-16), so an old report citing it can say it was removed.
-- Fencing (review finding 1): claim_token is set at each claim; a result is recorded only under the current token and
-- status. attempts counts the claims of an indexing job. not_before delays a retry.
-- Version: the next free one at the time of writing; renumber at rebase if another line took it (DECISIONS
-- "Parallel work after M1": no reserved ranges).

create table policy_documents (
  id             uuid primary key,
  org_id         uuid not null references organizations (id),
  plugin_id      text not null,
  file_name      text not null,
  file_key       text not null,
  size_bytes     bigint not null,
  uploaded_at    timestamptz not null,
  uploaded_by    text,
  status         text not null
                 check (status in ('QUEUED', 'INDEXING', 'READY', 'FAILED', 'REMOVING', 'REMOVED')),
  attempts       integer not null default 0,
  claim_token    uuid,
  claimed_at     timestamptz,
  not_before     timestamptz,
  finished_at    timestamptz,
  passage_count  integer,
  error          text,
  constraint policy_documents_org_id unique (org_id, id)
);
create index policy_documents_org on policy_documents (org_id, uploaded_at desc);
-- The indexer's queue: work waiting or claimed.
create index policy_documents_work on policy_documents (status, uploaded_at)
  where status in ('QUEUED', 'INDEXING', 'REMOVING');

create table policy_passages (
  id           uuid primary key,
  org_id       uuid not null,
  document_id  uuid not null,
  seq          integer not null,
  chunk_id     text not null,   -- PolicyChunker's passage id, policy:<documentId>#<n>
  section      text not null,
  text         text not null,
  source       text,
  -- TI-01 in the schema: a passage belongs to a document of its own organization.
  constraint policy_passages_document foreign key (org_id, document_id)
    references policy_documents (org_id, id) on delete cascade,
  constraint policy_passages_chunk unique (org_id, chunk_id)
);
create index policy_passages_document on policy_passages (org_id, document_id, seq);

-- The app adds and updates documents (status changes, tombstones) but never deletes one; passages are replaced at
-- indexing and deleted at removal.
grant select, insert, update on policy_documents to ${appRole};
grant select, insert, delete on policy_passages to ${appRole};

-- DR-11, FR-16, FR-17: the approval requests a review hands off (hand-off mode). The session writes them before it
-- completes; the ApprovalActor reloads the unfinished ones after a restart and re-arms their timers from next_due_at.
-- A row changes only in a transaction that also inserts its audit event (owner decision, review finding 2).
-- Rows are never deleted (no delete grant); a request that ends without a decision is WITHDRAWN.

create table approval_requests (
  id             uuid primary key,   -- the action id (DR-02: a UUID)
  org_id         uuid not null references organizations (id),
  session_id     uuid not null,
  packet_id      uuid not null,
  plugin_id      text not null,
  action         jsonb not null,
  state          text not null check (state in ('OPEN', 'ESCALATED', 'APPROVED', 'EXECUTED', 'REJECTED', 'FAILED',
                                                'WITHDRAWN')),
  created_at     timestamptz not null,
  reminders      integer not null default 0,
  next_due_at    timestamptz not null,
  decided_by     text,
  decided_by_id  text,
  decided_at     timestamptz,
  reason         text,
  attempts       integer not null default 0,
  outbox_ref     text,
  version        bigint not null,
  constraint approval_requests_packet foreign key (org_id, packet_id) references packets (org_id, id)
);
create index approval_requests_packet_idx on approval_requests (org_id, packet_id, created_at);
create index approval_requests_org on approval_requests (org_id, created_at);
create index approval_requests_unfinished on approval_requests (state)
  where state in ('OPEN', 'ESCALATED', 'APPROVED');

grant select, insert, update on approval_requests to ${appRole};

-- FR-21, FR-22, FR-25, TI-01: packets, review runs, people's marks on findings, the audit log and the outbox, each
-- row with its organization. DR-02: uuid primary keys, timestamptz. The web app's own packet record is jsonb in
-- packets.data, and a finished report is jsonb in review_runs.report (DECISIONS "M1 under v0.3").

create table packets (
  id          uuid primary key,
  org_id      uuid not null references organizations (id),
  plugin_id   text not null,
  status      text not null,
  created_at  timestamptz not null,
  data        jsonb not null
);
create index packets_org on packets (org_id, created_at desc);
create index packets_status on packets (status);

create table review_runs (
  id           uuid primary key,          -- the session id
  org_id       uuid not null references organizations (id),
  packet_id    uuid not null references packets (id),
  status       text not null,
  finished_at  timestamptz not null,
  report       jsonb not null
);
create index review_runs_packet on review_runs (org_id, packet_id, finished_at desc);

create table finding_marks (
  id          uuid primary key,
  org_id      uuid not null references organizations (id),
  packet_id   uuid not null references packets (id),
  kind        text not null check (kind in ('DISMISSED', 'REVIEWED')),
  finding_id  text not null,
  user_name   text not null,
  marked_at   timestamptz not null,
  reason      text
);
create index finding_marks_packet on finding_marks (org_id, packet_id, marked_at);

-- DS-02: the audit log is insert-only. The app role may read and add events, never change or remove them.
create table audit_events (
  id             uuid primary key,
  org_id         uuid not null references organizations (id),
  session_id     uuid not null,
  seq            bigint not null,
  occurred_at    timestamptz not null,
  actor          text not null,
  event_type     text not null,
  payload        jsonb not null,
  latency_ms     bigint,
  input_tokens   bigint,
  output_tokens  bigint,
  constraint audit_events_seq unique (session_id, seq)
);
create index audit_events_session on audit_events (org_id, session_id, seq);

create table outbox_messages (
  id              uuid primary key,
  org_id          uuid not null references organizations (id),
  session_id      text,
  packet_id       text,
  action_id       text not null,
  action_type     text,
  recipient_role  text,
  body            text not null,
  approved_by     text,
  created_at      timestamptz not null,
  -- An approved action runs at most once.
  constraint outbox_messages_action unique (action_id)
);
create index outbox_messages_org on outbox_messages (org_id, created_at desc);

grant select, insert, update on packets to ${appRole};
grant select, insert on review_runs, finding_marks, outbox_messages to ${appRole};
grant select, insert on audit_events to ${appRole};

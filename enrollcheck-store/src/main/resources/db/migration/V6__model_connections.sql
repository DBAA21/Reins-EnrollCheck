-- LM-03, LM-07: an organization's own model connection per role (Reviewer, Judge). The API key is stored only
-- encrypted by the app's EncryptionService, bound to the organization and role; never in plain text. DR-02: uuid
-- primary key, timestamptz. Additive only (DR-11).

create table model_connections (
  id             uuid primary key,
  org_id         uuid not null references organizations (id),
  role           text not null check (role in ('REVIEWER', 'JUDGE')),
  provider       text not null,
  base_url       text,
  model_id       text not null,
  encrypted_key  text,
  capabilities   jsonb not null,
  tested_at      timestamptz not null,
  updated_at     timestamptz not null,
  constraint model_connections_role unique (org_id, role)
);

-- Removing a connection returns the role to the platform default.
grant select, insert, update, delete on model_connections to ${appRole};

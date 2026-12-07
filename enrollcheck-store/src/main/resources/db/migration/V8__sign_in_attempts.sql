-- DR-14: sign-in attempts, for the per-account and per-address limits. Keys are HMAC-SHA256 pseudonyms of the
-- lower-cased email and of the client address (owner decision Q4); the raw values are never stored. Not organization
-- data: an attempt for an unknown email belongs to no organization, so this table has no org_id (a listed exception
-- to TI-01, like the V2 session tables). Rows older than 24 hours are removed on insert.

create table sign_in_attempts (
  id            uuid primary key,
  account_key   text not null,
  ip_key        text not null,
  attempted_at  timestamptz not null,
  outcome       text not null check (outcome in ('PENDING', 'FAILED', 'SUCCEEDED', 'LOCKED', 'CLEARED'))
);
create index sign_in_attempts_account on sign_in_attempts (account_key, attempted_at);
create index sign_in_attempts_ip on sign_in_attempts (ip_key, attempted_at);
create index sign_in_attempts_time on sign_in_attempts (attempted_at);

grant select, insert, update, delete on sign_in_attempts to ${appRole};

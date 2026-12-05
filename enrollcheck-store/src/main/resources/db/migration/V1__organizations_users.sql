-- D17, requirements section 4: organizations, the plugins each one enabled, and user accounts.
-- DR-02: uuid primary keys, timestamptz in UTC. TI-01: every organization-owned table carries org_id.
-- ${appRole} is the role the app connects as; this migration runs as the schema owner (DS-02).
-- Released migrations are never edited (CLAUDE.md, deployment readiness): add a new V<n> file instead.

create table organizations (
  id          uuid primary key,
  name        text not null,
  created_at  timestamptz not null
);

-- AC-03: organization names are unique without case.
create unique index organizations_name_key on organizations (lower(name));

create table organization_plugins (
  id          uuid primary key,
  org_id      uuid not null references organizations (id),
  plugin_id   text not null,
  enabled_at  timestamptz not null,
  constraint organization_plugins_once unique (org_id, plugin_id)
);

create table users (
  id               uuid primary key,
  org_id           uuid references organizations (id),
  name             text not null,
  email            text not null,
  role             text not null check (role in ('PLATFORM_ADMIN', 'ORG_ADMIN', 'STAFF')),
  password_hash    text not null,
  active           boolean not null default true,
  created_at       timestamptz not null,
  last_sign_in_at  timestamptz,
  -- A platform admin belongs to no organization; everyone else to exactly one.
  constraint users_platform_admin_has_no_org check ((role = 'PLATFORM_ADMIN') = (org_id is null))
);

create unique index users_email_key on users (lower(email));
create index users_org on users (org_id);

grant select, insert, update, delete on organizations, organization_plugins, users to ${appRole};

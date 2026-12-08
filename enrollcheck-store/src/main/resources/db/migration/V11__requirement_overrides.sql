-- KL-04, KL-05, TI-01: an organization's requirement changes. ADD: a requirement the organization added (ORG-n, a
-- document of document_type must be on file). TIGHTEN: a stricter limit on one check of a plugin requirement
-- (check_kind, check_field and plugin_unit name the check; value and plugin_value are in unit, the plugin's unit except
-- years, counted in months). Each change cites a passage of one of the organization's own policy documents.
-- Rows are never deleted: undoing a change sets removed_at and removed_by ('superseded' when the system retired a
-- change that no longer applied to the plugin). ORG-n is never reused. Offboarding (DR-16) deletes these rows before
-- the policy documents they cite.
-- Version: the next free one at the time of writing; renumber at rebase if another line took it (DECISIONS
-- "Parallel work after M1": no reserved ranges).

create table requirement_overrides (
  id                  uuid primary key,
  org_id              uuid not null references organizations (id),
  plugin_id           text not null,
  kind                text not null check (kind in ('ADD', 'TIGHTEN')),
  requirement_id      text not null,
  check_kind          text,
  check_field         text,
  plugin_unit         text,
  unit                text,
  check_index         integer,
  value               bigint,
  plugin_value        bigint,
  description         text,
  document_type       text,
  policy_document_id  uuid not null,
  policy_chunk_id     text not null,
  created_at          timestamptz not null,
  created_by          text,
  removed_at          timestamptz,
  removed_by          text,
  -- TI-01 in the schema: a change cites a policy document of its own organization.
  constraint requirement_overrides_policy foreign key (org_id, policy_document_id)
    references policy_documents (org_id, id),
  constraint requirement_overrides_chunk
    check (policy_chunk_id like 'policy:' || policy_document_id::text || '#%'),
  constraint requirement_overrides_add check (kind <> 'ADD' or (
    requirement_id ~ '^ORG-[1-9][0-9]*$' and description is not null and document_type is not null
    and check_kind is null and value is null)),
  constraint requirement_overrides_tighten check (kind <> 'TIGHTEN' or (
    requirement_id !~ '^ORG-' and check_kind in ('expiry', 'deadline') and check_field is not null
    and plugin_unit is not null and unit in ('days', 'businessDays', 'months') and check_index >= 0
    and value >= 1 and plugin_value > value and description is null)),
  constraint requirement_overrides_removed check ((removed_at is null) = (removed_by is null))
);
-- ORG-n is never reused, removed rows included.
create unique index requirement_overrides_added on requirement_overrides (org_id, plugin_id, requirement_id)
  where kind = 'ADD';
-- One active stricter value per check.
create unique index requirement_overrides_active_tighten
  on requirement_overrides (org_id, plugin_id, requirement_id, check_kind, check_field)
  where kind = 'TIGHTEN' and removed_at is null;
create index requirement_overrides_active on requirement_overrides (org_id, plugin_id) where removed_at is null;
create index requirement_overrides_citing on requirement_overrides (org_id, policy_document_id)
  where removed_at is null;

-- The app adds changes and marks them removed, but never deletes one.
grant select, insert, update on requirement_overrides to ${appRole};

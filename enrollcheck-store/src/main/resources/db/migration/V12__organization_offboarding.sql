-- DR-16 (line O, minimal scope): deleting one organization and all of its data.
--
-- organizations.lifecycle: ACTIVE, or DELETING once a platform admin asked for the deletion. A DELETING organization's
-- users can't sign in, its sessions are refused, and background work (policy indexing, approval reloads, the startup
-- reconcile, new packets) skips it. There is no way back to ACTIVE (no cancel in this scope).
--
-- org_offboardings: the deletion job and, once DONE, its record. No foreign key to organizations on purpose: the row
-- outlives the organization. It holds no personal data and no organization data: the organization's id, the platform
-- admin's account id, times, the step, the claim token, a fixed error sentence, the number of rows/nodes/files
-- removed per place, and the organization's monthly usage counts (DR-15) for the platform's history. It is the one
-- place the deleted organization's id remains (DECISIONS "Line O").
--
-- delete_organization_data(org, account_keys): the only way rows of the insert-only tables (DS-02: packets,
-- review_runs, finding_marks, approval_requests, audit_events, outbox_messages, policy_documents,
-- requirement_overrides) are ever deleted. It runs as this migration's owner (SECURITY DEFINER), so the app role
-- still has no DELETE grant on them. It refuses unless the organization is DELETING, deletes everything in one
-- transaction in a fixed, foreign-key-safe order, and does nothing when the organization is already gone. Rows
-- without org_id go too: the users' sign-in sessions (by principal email) and sign-in attempts (by the account keys
-- the app computes, HMAC of the lower-cased email, core.secrets.Pseudonymizer). A new organization-owned table must
-- be added here (the catalog coverage test fails otherwise).
-- Version: the next free one at the time of writing; renumber at rebase if another line took it (DECISIONS
-- "Parallel work after M1": no reserved ranges).

alter table organizations
  add column lifecycle text not null default 'ACTIVE' check (lifecycle in ('ACTIVE', 'DELETING'));

create table org_offboardings (
  id            uuid primary key,
  org_id        uuid not null,              -- no foreign key: the record outlives the organization
  requested_by  uuid not null,              -- the platform admin's account id
  requested_at  timestamptz not null,
  state         text not null check (state in ('QUEUED', 'RUNNING', 'FAILED', 'DONE')),
  step          text not null check (step in ('DRAIN', 'GRAPH', 'FILES', 'DATABASE', 'VERIFY', 'DONE')),
  attempts      integer not null default 0,
  claim_token   uuid,
  claimed_at    timestamptz,
  not_before    timestamptz,
  updated_at    timestamptz not null,
  finished_at   timestamptz,
  last_error    text,
  counts        jsonb not null default '{}'::jsonb,
  usage         jsonb not null default '[]'::jsonb
);
-- At most one deletion in progress (or failed and waiting for a retry) per organization.
create unique index org_offboardings_open on org_offboardings (org_id) where state <> 'DONE';
create index org_offboardings_work on org_offboardings (state, requested_at) where state in ('QUEUED', 'RUNNING');

grant select, insert, update on org_offboardings to ${appRole};

create function delete_organization_data(p_org uuid, p_account_keys text[])
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_lifecycle text;
  v_counts jsonb := '{}'::jsonb;
  v_usage jsonb;
  n bigint;
begin
  if p_org is null then
    raise exception 'an organization id is required';
  end if;
  -- FOR UPDATE also blocks concurrent inserts that reference the organization until this transaction ends; they
  -- then fail their foreign key, so nothing of the organization can be added behind the deletes.
  select lifecycle into v_lifecycle from organizations where id = p_org for update;
  if not found then
    return null;  -- already deleted: nothing to do
  end if;
  if v_lifecycle <> 'DELETING' then
    raise exception 'organization % is not being deleted', p_org;
  end if;

  -- DR-15: the monthly counts stay in the job's record after the audit events that make them are gone.
  select coalesce(jsonb_agg(jsonb_build_object('month', to_char(u.month, 'YYYY-MM'), 'reviews', u.reviews,
           'llmCalls', u.llm_calls, 'inputTokens', u.input_tokens, 'outputTokens', u.output_tokens)
           order by u.month), '[]'::jsonb)
    into v_usage from org_usage_monthly u where u.org_id = p_org;

  -- Rows without org_id first: they are found through the users, who go last.
  delete from sign_in_attempts where account_key = any (coalesce(p_account_keys, '{}'::text[]));
  get diagnostics n = row_count; v_counts := v_counts || jsonb_build_object('sign_in_attempts', n);
  delete from spring_session
    where lower(principal_name) in (select lower(email) from users where org_id = p_org);
  get diagnostics n = row_count; v_counts := v_counts || jsonb_build_object('spring_session', n);

  -- Children before parents: requirement changes cite policy documents; passages, runs, marks and requests point
  -- at their packet or document.
  delete from requirement_overrides where org_id = p_org;
  get diagnostics n = row_count; v_counts := v_counts || jsonb_build_object('requirement_overrides', n);
  delete from policy_passages where org_id = p_org;
  get diagnostics n = row_count; v_counts := v_counts || jsonb_build_object('policy_passages', n);
  delete from policy_documents where org_id = p_org;
  get diagnostics n = row_count; v_counts := v_counts || jsonb_build_object('policy_documents', n);
  delete from approval_requests where org_id = p_org;
  get diagnostics n = row_count; v_counts := v_counts || jsonb_build_object('approval_requests', n);
  delete from finding_marks where org_id = p_org;
  get diagnostics n = row_count; v_counts := v_counts || jsonb_build_object('finding_marks', n);
  delete from review_runs where org_id = p_org;
  get diagnostics n = row_count; v_counts := v_counts || jsonb_build_object('review_runs', n);
  delete from outbox_messages where org_id = p_org;
  get diagnostics n = row_count; v_counts := v_counts || jsonb_build_object('outbox_messages', n);
  delete from audit_events where org_id = p_org;
  get diagnostics n = row_count; v_counts := v_counts || jsonb_build_object('audit_events', n);
  delete from packets where org_id = p_org;
  get diagnostics n = row_count; v_counts := v_counts || jsonb_build_object('packets', n);
  delete from model_connections where org_id = p_org;
  get diagnostics n = row_count; v_counts := v_counts || jsonb_build_object('model_connections', n);
  delete from organization_plugins where org_id = p_org;
  get diagnostics n = row_count; v_counts := v_counts || jsonb_build_object('organization_plugins', n);
  delete from users where org_id = p_org;
  get diagnostics n = row_count; v_counts := v_counts || jsonb_build_object('users', n);
  delete from organizations where id = p_org;
  get diagnostics n = row_count; v_counts := v_counts || jsonb_build_object('organizations', n);

  -- The record, in the same transaction: the counts and usage can't be lost between the deletes and the job's update.
  update org_offboardings set counts = counts || v_counts, usage = v_usage
    where org_id = p_org and state <> 'DONE';
  return v_counts;
end
$$;

revoke all on function delete_organization_data(uuid, text[]) from public;
grant execute on function delete_organization_data(uuid, text[]) to ${appRole};

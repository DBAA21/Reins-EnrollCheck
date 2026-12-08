-- DR-16 (line O, minimal scope): deleting one organization and all of its data.
--
-- organizations.lifecycle: ACTIVE, or DELETING once a platform admin asked for the deletion. A DELETING organization's
-- users can't sign in, its sessions are refused, and background work (policy indexing, approval reloads, the startup
-- reconcile, new packets, graph writes) skips it. There is no way back to ACTIVE (no cancel in this scope). The app
-- role can't set it: it has column-level UPDATE and INSERT on organizations without lifecycle, and no DELETE.
--
-- org_offboardings: the deletion job and, once DONE, its record. No foreign key to organizations on purpose: the row
-- outlives the organization. It holds no personal data and no organization data: the organization's id, the platform
-- admin's account id, times, the step, the claim token, a fixed error sentence, the number of rows/nodes/files
-- removed per place, and the organization's monthly usage counts (DR-15) for the platform's history. It is the one
-- place the deleted organization's id remains (DECISIONS "Line O"). The app role can't insert a job and can update
-- only the job's progress columns (not its organization, requester or usage).
--
-- request_organization_deletion(org, requested_by, job, now): the only way an organization becomes DELETING and gets
-- a job, in one transaction, and only for an active platform admin as the requester.
--
-- delete_organization_data(org, job, token, account_keys): the only way rows of the insert-only tables (DS-02:
-- packets, review_runs, finding_marks, approval_requests, audit_events, outbox_messages, policy_documents,
-- requirement_overrides) are ever deleted. It runs as this migration's owner (SECURITY DEFINER), so the app role still
-- has no DELETE grant on them. It refuses unless the given job is RUNNING at its DATABASE step for this organization
-- under the given claim token, and unless the organization (while it exists) is DELETING. It deletes everything in one
-- transaction in a fixed, foreign-key-safe order. Run again (a retry after VERIFY found rows), it deletes whatever
-- still carries the organization's id; once nothing does, it changes nothing but the job's record. Rows without
-- org_id go too: the users' sign-in sessions (by principal email) and sign-in attempts (by the account keys the app
-- computes, HMAC of the lower-cased email, core.secrets.Pseudonymizer). A new organization-owned table must be added
-- here (the catalog coverage test fails otherwise).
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
  step          text not null check (step in ('DRAIN', 'GRAPH', 'FILES', 'DATABASE', 'VERIFY', 'SETTLE', 'DONE')),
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

-- DS-02 for the lifecycle and the job record. When the app connects as the schema owner (local runs without
-- POSTGRES_MIGRATION_USER) the owner keeps its rights; no grant can restrict an owner.
do $do$
begin
  if current_user::text <> trim(both '"' from '${appRole}') then
    revoke insert, update, delete on organizations from ${appRole};
    grant insert (id, name, created_at, time_zone, email_sender_name, escalation_contact_name,
                  escalation_contact_email, settings_updated_at, settings_updated_by) on organizations to ${appRole};
    grant update (name, email_sender_name, escalation_contact_name, escalation_contact_email, time_zone,
                  settings_updated_at, settings_updated_by) on organizations to ${appRole};
    grant select on org_offboardings to ${appRole};
    grant update (state, step, attempts, claim_token, claimed_at, not_before, updated_at, finished_at, last_error,
                  counts) on org_offboardings to ${appRole};
  end if;
end
$do$;

create function request_organization_deletion(p_org uuid, p_requested_by uuid, p_job uuid, p_now timestamptz)
returns boolean
language plpgsql
security definer
set search_path = public, pg_temp
as $$
begin
  if p_org is null or p_job is null or p_now is null then
    raise exception 'an organization, a job id and a time are required';
  end if;
  if not exists (select 1 from users where id = p_requested_by and role = 'PLATFORM_ADMIN' and active) then
    raise exception 'only an active platform admin can delete an organization';
  end if;
  update organizations set lifecycle = 'DELETING' where id = p_org and lifecycle = 'ACTIVE';
  if not found then
    return false;  -- no such organization, or it is already being deleted
  end if;
  insert into org_offboardings (id, org_id, requested_by, requested_at, state, step, updated_at)
    values (p_job, p_org, p_requested_by, p_now, 'QUEUED', 'DRAIN', p_now);
  return true;
end
$$;

create function delete_organization_data(p_org uuid, p_job uuid, p_token uuid, p_account_keys text[])
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_lifecycle text;
  v_found boolean;
  v_counts jsonb := '{}'::jsonb;
  v_usage jsonb;
  n bigint;
begin
  if p_org is null or p_job is null or p_token is null then
    raise exception 'an organization, a job and its claim token are required';
  end if;
  -- The job must hold the organization at its database step under this very claim: no deletion without a request,
  -- and a stale claim can't delete.
  perform 1 from org_offboardings
    where id = p_job and org_id = p_org and state = 'RUNNING' and step = 'DATABASE' and claim_token = p_token
    for update;
  if not found then
    raise exception 'no deletion job holds organization % at its database step', p_org;
  end if;
  -- FOR UPDATE also blocks concurrent inserts that reference the organization until this transaction ends; they
  -- then fail their foreign key, so nothing of the organization can be added behind the deletes.
  select lifecycle into v_lifecycle from organizations where id = p_org for update;
  v_found := found;
  if v_found and v_lifecycle <> 'DELETING' then
    raise exception 'organization % is not being deleted', p_org;
  end if;

  if v_found then
    -- DR-15: the monthly counts stay in the job's record after the audit events that make them are gone.
    select coalesce(jsonb_agg(jsonb_build_object('month', to_char(u.month, 'YYYY-MM'), 'reviews', u.reviews,
             'llmCalls', u.llm_calls, 'inputTokens', u.input_tokens, 'outputTokens', u.output_tokens)
             order by u.month), '[]'::jsonb)
      into v_usage from org_usage_monthly u where u.org_id = p_org;
  end if;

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

  -- The record, in the same transaction: this run's counts are added to earlier runs', and the usage is kept from
  -- the run that still found the organization.
  update org_offboardings j set
    counts = (select coalesce(jsonb_object_agg(k.key, coalesce((j.counts ->> k.key)::bigint, 0)
                + coalesce((v_counts ->> k.key)::bigint, 0)), '{}'::jsonb)
              from (select jsonb_object_keys(j.counts) as key union select jsonb_object_keys(v_counts)) k),
    usage = case when v_found then v_usage else j.usage end
    where j.id = p_job;
  return v_counts;
end
$$;

revoke all on function request_organization_deletion(uuid, uuid, uuid, timestamptz) from public;
grant execute on function request_organization_deletion(uuid, uuid, uuid, timestamptz) to ${appRole};
revoke all on function delete_organization_data(uuid, uuid, uuid, text[]) from public;
grant execute on function delete_organization_data(uuid, uuid, uuid, text[]) to ${appRole};

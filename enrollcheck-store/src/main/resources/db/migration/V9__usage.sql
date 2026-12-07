-- DR-15: usage per organization and calendar month (UTC), counted from the audit log: reviews are SESSION_STARTED
-- events, LLM calls are LLM_RESPONSE events with their token sums. Counts only, never contents (TI-07).

create index audit_events_org_time on audit_events (org_id, occurred_at);

create view org_usage_monthly as
select org_id,
       (date_trunc('month', occurred_at at time zone 'UTC'))::date as month,
       count(*) filter (where event_type = 'SESSION_STARTED') as reviews,
       count(*) filter (where event_type = 'LLM_RESPONSE') as llm_calls,
       coalesce(sum(input_tokens) filter (where event_type = 'LLM_RESPONSE'), 0) as input_tokens,
       coalesce(sum(output_tokens) filter (where event_type = 'LLM_RESPONSE'), 0) as output_tokens
from audit_events
where event_type in ('SESSION_STARTED', 'LLM_RESPONSE')
group by org_id, (date_trunc('month', occurred_at at time zone 'UTC'))::date;

grant select on org_usage_monthly to ${appRole};

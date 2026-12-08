import { useMemo, useState } from "react";
import {
  ArrowDownUp, Bell, Bot, ChevronDown, CircleAlert, CircleArrowUp, CircleCheck, Clock, Copy, Eye, FileText, Inbox, ListChecks,
  Search, ShieldAlert, ShieldCheck, UserCheck, Wrench, type LucideIcon,
} from "lucide-react";
import type { AuditEvent, AuditEventType } from "@/api/types";
import { Button } from "@/components/ui/button";
import { formatDate, formatTimeSeconds } from "@/lib/format";
import { Tooltip, TooltipContent, TooltipTrigger } from "@/components/ui/tooltip";
import { cn } from "@/lib/utils";

// DESIGN.md pattern e: plain labels and actors; internal names and raw JSON only in "Show technical details".
const EVENT: Record<AuditEventType, { label: string; icon: LucideIcon; actor?: string; group: string }> = {
  SESSION_STARTED: { label: "Review started", icon: FileText, actor: "Automated review", group: "Automated review" },
  PACKET_LOADED: { label: "Documents read", icon: FileText, actor: "Automated review", group: "Automated review" },
  GRAPH_LOADED: { label: "Packet recorded for lookups", icon: FileText, actor: "Automated review", group: "Automated review" },
  RETRIEVAL: { label: "Searched the regulations", icon: Search, actor: "Automated review", group: "Automated review" },
  LLM_REQUEST: { label: "Automated review step", icon: Bot, actor: "Automated review", group: "Automated review" },
  LLM_RESPONSE: { label: "Automated review step", icon: Bot, actor: "Automated review", group: "Automated review" },
  TOOL_CALL: { label: "Looked up information", icon: Wrench, actor: "Automated review", group: "Automated review" },
  RULE_RESULT: { label: "Checked a requirement", icon: ListChecks, actor: "Automated review", group: "Automated review" },
  FINDING_PROPOSED: { label: "Issue found", icon: CircleAlert, actor: "Automated review", group: "Automated review" },
  VERDICT: { label: "Second check", icon: ShieldCheck, actor: "Automated second check", group: "Second check" },
  ACTION_PROPOSED: { label: "Document request proposed", icon: Clock, actor: "Automated review", group: "Approvals" },
  APPROVAL_REQUESTED: { label: "Waiting for approval", icon: Clock, actor: "EnrollCheck", group: "Approvals" },
  APPROVAL_DECIDED: { label: "Decision", icon: UserCheck, group: "Decisions" },
  REMINDER: { label: "Approval reminder", icon: Bell, actor: "EnrollCheck", group: "Approvals" },
  ESCALATED: { label: "Escalated", icon: CircleArrowUp, actor: "EnrollCheck", group: "Approvals" },
  ACTION_EXECUTED: { label: "Saved to outbox", icon: Inbox, actor: "EnrollCheck", group: "Approvals" },
  FINDING_REVIEWED: { label: "Marked as reviewed", icon: UserCheck, group: "Decisions" },
  FINDING_DISMISSED: { label: "Issue dismissed", icon: UserCheck, group: "Decisions" },
  VALUE_REVEALED: { label: "Sensitive detail shown", icon: Eye, group: "Decisions" },
  ERROR: { label: "Problem", icon: CircleAlert, actor: "EnrollCheck", group: "Problems" },
  BUDGET_EXCEEDED: { label: "Spending limit reached", icon: CircleAlert, actor: "EnrollCheck", group: "Problems" },
  SESSION_COMPLETED: { label: "Review finished", icon: CircleCheck, actor: "Automated review", group: "Automated review" },
};

/** A newer server may send an event type this page doesn't know yet; show it plainly instead of failing. */
const OTHER = { label: "Other event", icon: FileText, actor: "EnrollCheck", group: "Automated review" };
const eventInfo = (t: AuditEventType) => EVENT[t] ?? OTHER;

/**
 * The events a person usually opens the audit log for: the review's start and end, the issues and their second
 * check, the document requests and every decision and problem. The many lookup steps in between are one filter away.
 */
const MAIN_STEPS: ReadonlySet<AuditEventType> = new Set<AuditEventType>([
  "SESSION_STARTED", "FINDING_PROPOSED", "VERDICT", "ACTION_PROPOSED", "APPROVAL_DECIDED", "REMINDER", "ESCALATED",
  "ACTION_EXECUTED", "FINDING_REVIEWED", "FINDING_DISMISSED", "VALUE_REVEALED", "ERROR", "BUDGET_EXCEEDED", "SESSION_COMPLETED",
]);
const MAIN = "Issues and decisions";
const ALL = "All events";
const GROUPS = [MAIN, ALL, "Automated review", "Second check", "Approvals", "Decisions", "Problems"];

export function inFilter(e: Pick<AuditEvent, "eventType">, group: string) {
  if (group === ALL) return true;
  if (group === MAIN) return MAIN_STEPS.has(e.eventType);
  return eventInfo(e.eventType).group === group;
}

/** Opens on the main steps; a log that has none of them opens on every event instead of an empty list. */
export const defaultFilter = (events: Pick<AuditEvent, "eventType">[]) => (events.some((e) => inFilter(e, MAIN)) ? MAIN : ALL);

// Plain words for what each lookup step of the automated review did (DESIGN.md pattern e). The step's own name is
// internal (pattern h) and stays in the technical details.
const TOOL_WORDS: Record<string, (input: Record<string, unknown>) => string> = {
  record_document_fields: () => "Noted the details of a document",
  search_regulations: (i) => (typeof i.query === "string" && i.query ? `Searched the regulations for “${i.query}”` : "Searched the regulations"),
  check_requirement: (i) => (typeof i.requirementId === "string" ? `Ran the checks for requirement ${i.requirementId}` : "Ran the checks for a requirement"),
  missing_documents: () => "Looked up which documents are missing",
  requirements_for: (i) => (typeof i.requirementId === "string" ? `Looked up requirement ${i.requirementId}` : "Looked up the requirements"),
  citations_for: (i) => (typeof i.requirementId === "string" ? `Looked up the rules behind requirement ${i.requirementId}` : "Looked up the rules behind a requirement"),
  submit_findings: () => "Handed in the issues it found",
  submit_revisions: () => "Handed in its revised issues",
  submit_verdicts: () => "Recorded the second check's answers",
};

const CHECK_WORDS: Record<string, string> = {
  presence: "on file",
  signature: "signed",
  expiry: "still valid",
  deadline: "on time",
  consistency: "matches the other documents",
};

/**
 * The one-line summary of an event. The server writes it; where it only says "Looked up information", the payload
 * says what was looked up. A requirement check names which check it was when the payload says so.
 */
export function eventSummary(
  e: Pick<AuditEvent, "eventType" | "summary" | "payload">,
  findings: { findingId: string; summary: string }[] = [],
): string {
  // An issue is named by its sentence, not its internal ID (DESIGN.md pattern h); the ID stays in the details.
  return namedIssues(plainSummary(e), findings);
}

function namedIssues(text: string, findings: { findingId: string; summary: string }[]) {
  let out = text;
  for (const f of [...findings].sort((a, b) => b.findingId.length - a.findingId.length)) {
    if (!f.findingId || !out.includes(f.findingId)) continue;
    const quoted = `“${f.summary.trim().replace(/\.$/, "")}”`;
    out = out.split(`issue ${f.findingId}`).join(`the issue ${quoted}`).split(f.findingId).join(quoted);
  }
  return out;
}

function plainSummary(e: Pick<AuditEvent, "eventType" | "summary" | "payload">): string {
  const p = (e.payload && typeof e.payload === "object" ? e.payload : {}) as Record<string, unknown>;
  if (e.eventType === "TOOL_CALL" && /^looked up information/i.test(e.summary.trim()) && typeof p.tool === "string") {
    const words = TOOL_WORDS[p.tool];
    if (words) {
      const input = (p.input && typeof p.input === "object" ? p.input : {}) as Record<string, unknown>;
      return words(input) + (p.isError === true ? " (it didn't work)" : "");
    }
  }
  if (e.eventType === "RULE_RESULT") {
    // The check's kind: a `checkKind` field when the server sends one, else the suffix of the rule's ID ("R-1:presence").
    const raw = typeof p.checkKind === "string" ? p.checkKind : typeof p.ruleId === "string" ? p.ruleId.split(":")[1] : undefined;
    const kind = raw ? CHECK_WORDS[raw] : undefined;
    const doc = typeof p.documentLabel === "string" && p.documentLabel ? p.documentLabel : undefined;
    const extra = [kind && `check: ${kind}`, doc].filter(Boolean).join(", ");
    // A newer server names the check itself ("…, on-file check: passed"); then nothing is added.
    if (extra && !/\bcheck\b/i.test(e.summary)) return `${e.summary} (${extra})`;
  }
  return e.summary;
}

export function AuditTimeline({
  events,
  downloadUrl,
  findings = [],
}: {
  events: AuditEvent[];
  downloadUrl: string;
  /** The packet's findings, so summaries name an issue by its sentence. */
  findings?: { findingId: string; summary: string }[];
}) {
  const [newestFirst, setNewestFirst] = useState(false);
  const [group, setGroup] = useState(() => defaultFilter(events));

  const days = useMemo(() => {
    const list = events
      .filter((e) => inFilter(e, group))
      .sort((a, b) => (newestFirst ? b.seq - a.seq : a.seq - b.seq));
    const byDay = new Map<string, AuditEvent[]>();
    for (const e of list) {
      const day = formatDate(e.timestamp);
      byDay.set(day, [...(byDay.get(day) ?? []), e]);
    }
    return [...byDay.entries()];
  }, [events, group, newestFirst]);

  return (
    <div className="grid gap-xl">
      <div className="flex flex-wrap items-end justify-between gap-md">
        <div className="grid gap-xs">
          <label htmlFor="audit-filter" className="text-body-medium">
            Show
          </label>
          <select
            id="audit-filter"
            value={group}
            onChange={(e) => setGroup(e.target.value)}
            className="min-h-11 rounded-md border border-border-control bg-canvas px-[14px] text-body"
          >
            {GROUPS.map((g) => (
              <option key={g}>{g}</option>
            ))}
          </select>
        </div>
        <div className="flex flex-wrap gap-xs">
          <Button variant="ghost" type="button" aria-pressed={newestFirst} onClick={() => setNewestFirst((v) => !v)}>
            <ArrowDownUp aria-hidden="true" />
            {newestFirst ? "Show oldest first" : "Show newest first"}
          </Button>
          <Button variant="ghost" asChild>
            <a href={downloadUrl} download="audit-log.jsonl" className="no-underline">
              Download raw log
            </a>
          </Button>
        </div>
      </div>

      {days.length === 0 && <p className="text-ink-muted">No events match this filter.</p>}
      {days.map(([day, list]) => (
        <section key={day} className="grid gap-sm" aria-label={day}>
          <h2 className="text-heading-sm">{day}</h2>
          <ol className="overflow-hidden rounded-lg border border-hairline">
            {list.map((e) => (
              <AuditRow key={e.seq} event={e} findings={findings} />
            ))}
          </ol>
        </section>
      ))}
    </div>
  );
}

function AuditRow({ event: e, findings }: { event: AuditEvent; findings: { findingId: string; summary: string }[] }) {
  const [open, setOpen] = useState(false);
  const meta = eventInfo(e.eventType);
  const Icon = e.eventType === "VERDICT" && /reject|disagree/i.test(e.summary) ? ShieldAlert : meta.icon;
  const raw = JSON.stringify(e.payload, null, 2);
  const detailsId = `audit-details-${e.seq}`;
  const toggle = open ? "Hide technical details" : "Show technical details";
  // DESIGN.md pattern e: one compact row; a summary that only repeats the label isn't shown twice.
  const text = eventSummary(e, findings);
  const summary = text.trim() === meta.label ? "" : text;
  return (
    <li className="border-b border-hairline last:border-b-0">
      <div className="grid min-h-12 grid-cols-[minmax(0,1fr)_auto] items-center gap-x-md py-xxs pr-xxs pl-lg">
        <div className="grid items-baseline gap-x-md gap-y-xxs py-xs md:grid-cols-[120px_250px_minmax(0,1fr)] xl:grid-cols-[120px_250px_minmax(0,1fr)_180px]">
          <time dateTime={e.timestamp} className="text-body-sm text-ink-muted tabular-nums">
            {formatTimeSeconds(e.timestamp)}
          </time>
          <span className="inline-flex items-center gap-xs self-center text-body-medium">
            <Icon className="size-4 shrink-0 text-ink-muted" aria-hidden="true" />
            {meta.label}
          </span>
          <span className="min-w-0 break-words">{summary}</span>
          <span className="text-body-sm text-ink-muted md:col-start-3 xl:col-start-auto">{e.user ?? meta.actor ?? "EnrollCheck"}</span>
        </div>
        <Tooltip>
          <TooltipTrigger asChild>
            <Button
              variant="ghost"
              size="icon"
              type="button"
              aria-label={toggle}
              aria-expanded={open}
              aria-controls={detailsId}
              onClick={() => setOpen((o) => !o)}
            >
              <ChevronDown className={cn("transition-transform duration-150", open && "rotate-180")} aria-hidden="true" />
            </Button>
          </TooltipTrigger>
          <TooltipContent>{toggle}</TooltipContent>
        </Tooltip>
      </div>
      {open && (
        <div id={detailsId} className="grid gap-sm px-lg pb-md">
          <dl className="grid grid-cols-[max-content_minmax(0,1fr)] gap-x-md gap-y-xxs text-body-sm">
            <dt className="text-ink-muted">Component</dt>
            <dd><code className="text-code">{e.actor}</code></dd>
            <dt className="text-ink-muted">Event</dt>
            <dd><code className="text-code">{e.eventType}</code></dd>
            <dt className="text-ink-muted">Sequence</dt>
            <dd><code className="text-code">{e.seq}</code></dd>
            {e.model && (<><dt className="text-ink-muted">Model</dt><dd><code className="text-code">{e.model}</code></dd></>)}
            {e.latencyMs !== undefined && (<><dt className="text-ink-muted">Duration</dt><dd>{e.latencyMs.toLocaleString("en-US")} ms</dd></>)}
            {(e.inputTokens !== undefined || e.outputTokens !== undefined) && (
              <><dt className="text-ink-muted">Tokens</dt><dd>{(e.inputTokens ?? 0).toLocaleString("en-US")} in / {(e.outputTokens ?? 0).toLocaleString("en-US")} out</dd></>
            )}
          </dl>
          <div className="relative rounded-md bg-surface">
            <Button
              variant="ghost"
              type="button"
              className="absolute top-xxs right-xxs"
              onClick={() => navigator.clipboard?.writeText(raw)}
            >
              <Copy aria-hidden="true" />
              Copy
            </Button>
            <pre className="max-h-[360px] overflow-auto px-md py-sm pr-[110px] font-mono text-code whitespace-pre-wrap" tabIndex={0} aria-label="Raw JSON">
              {raw}
            </pre>
          </div>
        </div>
      )}
    </li>
  );
}

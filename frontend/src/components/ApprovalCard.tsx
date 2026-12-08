import { useId, useState } from "react";
import { Link } from "react-router";
import type { Action } from "@/api/types";
import { Button } from "@/components/ui/button";
import { Label } from "@/components/ui/label";
import { Textarea } from "@/components/ui/textarea";
import { Notification } from "@/components/Notification";
import { ReasonDialog } from "@/components/ReasonDialog";
import { StatusTag } from "@/components/StatusTag";
import { ACTION_STATUS, APPROVAL_REMINDER } from "@/lib/status";
import { formatDateTime, formatTime, plural } from "@/lib/format";
import { issueLabels } from "@/lib/labels";

// DESIGN.md pattern d: the full document request exactly as it will be saved, then "Edit draft" (UI-08),
// "Reject" (secondary, asks for a reason) and "Approve" (primary). Read-only once decided (Outbox, pattern l).
// v1 copy never says "send" or "sent" (FR-18).
// An ESCALATED request can still be decided by an Org admin (DECISIONS, M3 line A, plan Q2); for anyone else
// the controls are hidden, not disabled (UI-15), and the server answers 403.
export function ApprovalCard({
  action: a,
  onDecide,
  canDecideEscalated = false,
  issues,
}: {
  action: Action;
  onDecide: (decision: "APPROVE" | "REJECT", options?: { reason?: string; editedDraft?: string }) => Promise<void>;
  /** True for an Org admin. */
  canDecideEscalated?: boolean;
  /** The packet's findings, so "Based on" names the issues by their sentence instead of their IDs. */
  issues?: { findingId: string; summary: string }[];
}) {
  const pending = a.status === "PENDING_APPROVAL";
  const decidable = pending || (a.status === "ESCALATED" && canDecideEscalated);
  const [busy, setBusy] = useState(false);
  const [draft, setDraft] = useState<string | null>(null);
  const [draftError, setDraftError] = useState(false);
  const titleId = useId();
  const draftId = useId();
  const editing = decidable && draft !== null;

  const run = async (fn: () => Promise<void>) => {
    if (busy) return;
    setBusy(true);
    try {
      await fn();
    } finally {
      setBusy(false);
    }
  };

  return (
    <article aria-labelledby={titleId} className="grid gap-lg rounded-lg border border-hairline bg-canvas p-xl">
      <header className="grid gap-sm">
        <div className="flex flex-wrap items-center gap-sm">
          <StatusTag status={ACTION_STATUS[a.status]} />
          {a.approvalReminders > 0 && pending && <StatusTag status={APPROVAL_REMINDER(a.approvalReminders, a.maxApprovalReminders)} />}
        </div>
        <h2 id={titleId} className="text-heading-md">
          Document request to {a.recipientName || a.recipientRole}
        </h2>
        <p className="text-body-sm text-ink-muted">
          For <Link to={`/packets/${a.packetId}`}>{a.applicantName}</Link> · Created {formatDateTime(a.createdAt)}
          {pending && a.escalatesAt ? ` · Escalates at ${formatTime(a.escalatesAt)}` : ""}
        </p>
      </header>

      {a.status === "ESCALATED" && (
        <Notification tone="caution" title="Escalated">
          {a.decisionNote ?? `No decision after ${a.maxApprovalReminders} approval reminders. An admin needs to decide.`}
        </Notification>
      )}
      {a.hidesSensitive && <p className="text-body-sm text-ink-muted">Sensitive details are hidden here and in the email.</p>}
      {a.staffNote && (a.status === "PENDING_APPROVAL" || a.status === "ESCALATED") && (
        // A note for staff, not part of the email: outside the email text, so it is never saved to the outbox.
        <p className="text-body-sm text-ink-muted">{a.staffNote}</p>
      )}

      <dl className="grid grid-cols-[max-content_minmax(0,1fr)] gap-x-md gap-y-xxs">
        <dt className="text-ink-muted">To</dt>
        <dd>
          {a.recipientName ? `${a.recipientName} (${a.recipientRole})` : a.recipientRole} &lt;{a.recipientEmail}&gt;
        </dd>
        {a.subject && (
          <>
            <dt className="text-ink-muted">Subject</dt>
            <dd>{a.subject}</dd>
          </>
        )}
      </dl>
      {editing ? (
        <div className="grid max-w-[680px] gap-xs">
          <Label htmlFor={draftId}>Email text</Label>
          <Textarea
            id={draftId}
            rows={12}
            value={draft}
            aria-invalid={draftError || undefined}
            aria-describedby={`${draftId}-help${draftError ? ` ${draftId}-err` : ""}`}
            onChange={(e) => {
              setDraft(e.target.value);
              if (e.target.value.trim()) setDraftError(false);
            }}
          />
          <p id={`${draftId}-help`} className="text-body-sm text-ink-muted">
            Your edited version is saved to the outbox, and the change is recorded in the audit log.
          </p>
          {draftError && (
            <p id={`${draftId}-err`} className="text-body-sm text-danger-fg">
              Write the email text before approving.
            </p>
          )}
        </div>
      ) : (
        <div className="max-w-[680px] rounded-lg border border-hairline px-lg py-md whitespace-pre-wrap">{a.body}</div>
      )}
      <BasedOn action={a} issues={issues} />

      {editing ? (
        <footer className="flex flex-wrap justify-end gap-sm">
          <Button variant="ghost" type="button" onClick={() => { setDraft(null); setDraftError(false); }}>
            Cancel editing
          </Button>
          <Button
            variant="primary"
            type="button"
            aria-busy={busy}
            onClick={() =>
              run(async () => {
                if (!draft?.trim()) {
                  setDraftError(true);
                  document.getElementById(draftId)?.focus();
                  return;
                }
                await onDecide("APPROVE", { editedDraft: draft });
                setDraft(null);
              })
            }
          >
            Approve edited version
          </Button>
        </footer>
      ) : decidable ? (
        <footer className="flex flex-wrap items-center gap-sm">
          <Button variant="secondary" type="button" onClick={() => setDraft(a.body)} disabled={busy}>
            Edit draft
          </Button>
          <div className="ml-auto flex flex-wrap gap-sm">
            <ReasonDialog
              trigger={(open) => (
                <Button variant="secondary" type="button" onClick={open} disabled={busy}>
                  Reject
                </Button>
              )}
              title="Reject this document request?"
              description="Nothing is saved to the outbox."
              label="Reason (required)"
              help="The reason is saved in the audit log."
              missing="Write a reason before rejecting."
              action="Reject"
              onConfirm={(reason) => run(() => onDecide("REJECT", { reason }))}
            />
            <Button variant="primary" type="button" aria-busy={busy} onClick={() => run(() => onDecide("APPROVE"))}>
              Approve
            </Button>
          </div>
        </footer>
      ) : (
        <div className="grid gap-xxs text-body-sm text-ink-muted">
          {a.status === "ESCALATED" ? (
            // The notification above says why; the system's own name and reason stay in the audit log.
            a.decidedAt && <p>Escalated at {formatDateTime(a.decidedAt)}</p>
          ) : a.decidedBy && (
            <p>
              {a.status === "EXECUTED" ? "Approved" : ACTION_STATUS[a.status].label} by {a.decidedBy}
              {a.decidedAt ? ` at ${formatDateTime(a.decidedAt)}` : ""}
              {a.reason ? `: ${a.reason}` : ""}
            </p>
          )}
          {a.editedBy && <p>Edited before approval by {a.editedBy}</p>}
          {a.outboxFile && (
            <details>
              <summary className="inline-flex min-h-11 cursor-pointer items-center rounded-sm px-sm text-button text-ink hover:bg-surface-hover">
                Technical details
              </summary>
              <p className="px-sm">
                Outbox file <code className="text-code">{a.outboxFile}</code>
              </p>
            </details>
          )}
        </div>
      )}
    </article>
  );
}

/**
 * DESIGN.md pattern d: the issues a document request is based on, as links, named by their sentence (the same
 * sentence once). Finding IDs are internal (pattern h), so until the sentences are known it links the packet.
 */
function BasedOn({ action: a, issues }: { action: Action; issues?: { findingId: string; summary: string }[] }) {
  if (a.findingIds.length === 0) return null;
  // The server's labels when it sends them; else the packet's issue sentences; else a link to the packet.
  const labels = a.findingLabels?.length
    ? issueLabels(a.findingIds.filter((id) => a.findingLabels!.some((l) => l.findingId === id)), a.findingLabels.map((l) => ({ findingId: l.findingId, summary: l.label })))
    : issues ? issueLabels(a.findingIds, issues) : [];
  if (labels.length === 0)
    return (
      <p className="text-body-sm">
        Based on <Link to={`/packets/${a.packetId}`}>{plural(a.findingIds.length, "issue")} in this packet</Link>
      </p>
    );
  return (
    <div className="grid gap-xxs text-body-sm">
      <p>Based on {labels.length === 1 ? "this issue" : "these issues"}:</p>
      <ul className="grid gap-xxs">
        {labels.map((l) => (
          <li key={l.findingId}>
            <Link to={`/packets/${a.packetId}#${l.findingId}`}>{l.summary}</Link>
          </li>
        ))}
      </ul>
    </div>
  );
}

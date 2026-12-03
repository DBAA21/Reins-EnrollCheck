import { useId, useState } from "react";
import { Link } from "react-router";
import type { Action } from "@/api/types";
import { Button } from "@/components/ui/button";
import { Dialog, DialogClose, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Label } from "@/components/ui/label";
import { Textarea } from "@/components/ui/textarea";
import { Notification } from "@/components/Notification";
import { StatusTag } from "@/components/StatusTag";
import { ACTION_STATUS, APPROVAL_REMINDER } from "@/lib/status";
import { formatDateTime, formatTime } from "@/lib/format";

// DESIGN.md pattern d: the full document request exactly as it will be saved, then "Reject" (secondary, asks
// for a reason) and "Approve" (primary). v1 copy never says "send" or "sent" (FR-18).
export function ApprovalCard({
  action: a,
  onDecide,
}: {
  action: Action;
  onDecide: (decision: "APPROVE" | "REJECT", reason?: string) => Promise<void>;
}) {
  const pending = a.status === "PENDING_APPROVAL";
  const [busy, setBusy] = useState(false);
  const titleId = useId();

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
          No decision after {a.maxApprovalReminders} approval reminders. An admin needs to decide.
        </Notification>
      )}
      {a.hidesSensitive && <p className="text-body-sm text-ink-muted">Sensitive details are hidden here and in the email.</p>}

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
      <div className="max-w-[680px] rounded-lg border border-hairline px-lg py-md whitespace-pre-wrap">{a.body}</div>
      {a.findingIds.length > 0 && (
        <p className="text-body-sm">
          Based on {a.findingIds.length === 1 ? "issue" : "issues"}{" "}
          {a.findingIds.map((id, i) => (
            <span key={id}>
              {i > 0 && ", "}
              <Link to={`/packets/${a.packetId}#${id}`}>{id}</Link>
            </span>
          ))}
        </p>
      )}

      {pending ? (
        <footer className="flex flex-wrap justify-end gap-sm">
          <RejectDialog busy={busy} onReject={async (reason) => {
            setBusy(true);
            await onDecide("REJECT", reason);
            setBusy(false);
          }} />
          <Button
            variant="primary"
            type="button"
            aria-busy={busy}
            onClick={async () => {
              if (busy) return;
              setBusy(true);
              await onDecide("APPROVE");
              setBusy(false);
            }}
          >
            Approve
          </Button>
        </footer>
      ) : (
        a.decidedBy && (
          <p className="text-body-sm text-ink-muted">
            {ACTION_STATUS[a.status].label} by {a.decidedBy}
            {a.decidedAt ? ` at ${formatDateTime(a.decidedAt)}` : ""}
            {a.reason ? `: ${a.reason}` : ""}
            {a.outboxFile ? ` · Outbox file ${a.outboxFile}` : ""}
          </p>
        )
      )}
    </article>
  );
}

function RejectDialog({ busy, onReject }: { busy: boolean; onReject: (reason: string) => Promise<void> }) {
  const [open, setOpen] = useState(false);
  const [reason, setReason] = useState("");
  const [error, setError] = useState(false);
  const id = useId();
  return (
    <Dialog
      open={open}
      onOpenChange={(o) => {
        setOpen(o);
        if (!o) setError(false);
      }}
    >
      <Button variant="secondary" type="button" onClick={() => setOpen(true)} disabled={busy}>
        Reject
      </Button>
      <DialogContent
        onInteractOutside={(e) => reason && e.preventDefault()}
      >
        <DialogHeader>
          <DialogTitle>Reject this document request?</DialogTitle>
          <DialogDescription>Nothing is saved to the outbox.</DialogDescription>
        </DialogHeader>
        <form
          className="grid gap-lg"
          noValidate
          onSubmit={async (e) => {
            e.preventDefault();
            if (!reason.trim()) {
              setError(true);
              document.getElementById(`${id}-reason`)?.focus();
              return;
            }
            await onReject(reason.trim());
            setOpen(false);
          }}
        >
          <div className="grid gap-xs">
            <Label htmlFor={`${id}-reason`}>Reason (required)</Label>
            <Textarea
              id={`${id}-reason`}
              value={reason}
              aria-invalid={error || undefined}
              aria-describedby={`${id}-help${error ? ` ${id}-err` : ""}`}
              onChange={(e) => {
                setReason(e.target.value);
                if (e.target.value.trim()) setError(false);
              }}
              onBlur={() => setError(!reason.trim())}
            />
            <p id={`${id}-help`} className="text-body-sm text-ink-muted">
              The reason is saved in the audit log.
            </p>
            {error && (
              <p id={`${id}-err`} className="text-body-sm text-danger-fg">
                Write a reason before rejecting.
              </p>
            )}
          </div>
          <DialogFooter>
            <DialogClose asChild>
              <Button variant="ghost" type="button">Cancel</Button>
            </DialogClose>
            <Button variant="primary" type="submit" aria-busy={busy}>
              Reject
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}

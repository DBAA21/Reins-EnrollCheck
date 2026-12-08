import { useState } from "react";
import { ArrowLeft, Inbox } from "lucide-react";
import type { Action, ActionStatus } from "@/api/types";
import { useApi, useLoad } from "@/api/context";
import { ApiError } from "@/api/http-client";
import { ApprovalCard } from "@/components/ApprovalCard";
import { useRole } from "@/components/Auth";
import { PageHeader } from "@/components/AppShell";
import { EmptyState, ErrorState, LoadingRows } from "@/components/States";
import { StatusTag } from "@/components/StatusTag";
import { useToast } from "@/components/Toast";
import { Button } from "@/components/ui/button";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { useMediaQuery } from "@/hooks/useMediaQuery";
import { ACTION_STATUS, APPROVAL_REMINDER } from "@/lib/status";
import { formatDateTime, waitingFor } from "@/lib/format";
import { cn } from "@/lib/utils";

// DESIGN.md pattern d: tabs per state; PROPOSED never appears in the queue, and approved document requests
// move to the Outbox screen (pattern l).
const TABS: { id: string; label: string; states: ActionStatus[] }[] = [
  { id: "waiting", label: "Waiting for approval", states: ["PENDING_APPROVAL"] },
  { id: "escalated", label: "Escalated", states: ["ESCALATED"] },
  { id: "rejected", label: "Rejected", states: ["REJECTED"] },
];

export function ApprovalsPage() {
  const api = useApi();
  const toast = useToast();
  const data = useLoad((a) => a.listApprovals(), []);
  const [tab, setTab] = useState("waiting");
  const [selected, setSelected] = useState<string | null>(null);
  const sideBySide = useMediaQuery("(min-width: 1024px)");
  const orgAdmin = useRole() === "ORG_ADMIN";
  const loaded = data.state === "ready" ? data.data : [];
  const shownTab = TABS.find((t) => t.id === tab)!;
  const shownList = loaded.filter((a) => shownTab.states.includes(a.status));
  const shownAction = shownList.find((a) => a.actionId === selected) ?? (sideBySide ? shownList[0] : undefined);
  // Only needed when the server doesn't name the issues itself (findingLabels).
  const issues = usePacketIssues(shownAction?.findingLabels?.length ? undefined : shownAction?.packetId);

  if (data.state === "loading") return <><PageHeader title="Approvals" /><LoadingRows label="Loading approvals" /></>;
  if (data.state === "error")
    return (
      <>
        <PageHeader title="Approvals" />
        <ErrorState title="We couldn't load the approvals." action={<Button onClick={data.reload}>Try again</Button>} />
      </>
    );

  const all = data.data;
  const decide = async (a: Action, decision: "APPROVE" | "REJECT", options: { reason?: string; editedDraft?: string } = {}) => {
    try {
      await api.decide(a.actionId, { decision, ...options });
      toast(
        decision === "REJECT"
          ? { tone: "success", title: "Rejected. Nothing was saved to the outbox." }
          : options.editedDraft
            ? { tone: "success", title: "Approved. Your edited version was saved to the outbox." }
            : { tone: "success", title: "Approved. The document request was saved to the outbox." },
      );
      data.reload();
    } catch (e) {
      const failed = decisionFailed(e);
      toast(failed.toast);
      if (failed.reload) data.reload();
    }
  };

  return (
    <>
      <PageHeader title="Approvals">
        <p className="text-ink-muted">Every document request waits here until a person approves or rejects it.</p>
      </PageHeader>
      <Tabs value={tab} onValueChange={(v) => { setTab(v); setSelected(null); }}>
        <TabsList aria-label="Approval states">
          {TABS.map((t) => (
            <TabsTrigger key={t.id} value={t.id}>
              {t.label} ({all.filter((a) => t.states.includes(a.status)).length})
            </TabsTrigger>
          ))}
        </TabsList>
        {TABS.map((t) => {
          const list = all.filter((a) => t.states.includes(a.status));
          const current = list.find((a) => a.actionId === selected) ?? (sideBySide ? list[0] : undefined);
          const showQueue = sideBySide || !current;
          return (
            <TabsContent key={t.id} value={t.id}>
              {list.length === 0 ? (
                <EmptyState icon={Inbox} title={`Nothing in “${t.label}”`}>
                  {t.id === "waiting" ? "No document request is waiting for a decision." : "No document requests here yet."}
                </EmptyState>
              ) : (
                <div className="grid gap-xl lg:grid-cols-[minmax(360px,2fr)_minmax(0,3fr)]">
                  {showQueue && (
                    <ul aria-label={`${t.label} queue`} className="self-start overflow-hidden rounded-lg border border-hairline">
                      {list.map((a) => (
                        <QueueRow key={a.actionId} action={a} selected={current?.actionId === a.actionId} onSelect={() => setSelected(a.actionId)} />
                      ))}
                    </ul>
                  )}
                  {current && (
                    <div className="grid content-start gap-sm">
                      {!sideBySide && (
                        <div>
                          <Button variant="ghost" type="button" onClick={() => setSelected(null)}>
                            <ArrowLeft aria-hidden="true" /> Back to queue
                          </Button>
                        </div>
                      )}
                      <ApprovalCard action={current} issues={issues} canDecideEscalated={orgAdmin} onDecide={(d, o) => decide(current, d, o)} />
                    </div>
                  )}
                </div>
              )}
            </TabsContent>
          );
        })}
      </Tabs>
    </>
  );
}

/**
 * The findings of the packet a document request belongs to, so the preview can name the issues it is based on
 * (DESIGN.md pattern d) instead of showing their IDs. Undefined while loading or when the packet can't be loaded.
 */
export function usePacketIssues(packetId: string | undefined) {
  const p = useLoad((api) => (packetId ? api.getPacket(packetId).then((x) => x.findings) : Promise.resolve(undefined)), [packetId]);
  return p.state === "ready" ? p.data : undefined;
}

/**
 * A decision that failed. The server's reply says what happened (DECISIONS "Approval races and request origins"):
 * 409 already decided, 403 escalated (Org admin only), 503 "couldn't save" (nothing changed) or "couldn't confirm"
 * (refresh to see), so its message is shown as it is. Only when the server wasn't reached does the generic copy apply.
 * After a 403 or 409 the request changed state, so the list is loaded again.
 */
export function decisionFailed(e: unknown): { toast: { tone: "danger"; title: string; body?: string }; reload: boolean } {
  if (e instanceof ApiError && e.status > 0 && e.message)
    return { toast: { tone: "danger", title: e.message }, reload: e.status === 403 || e.status === 409 };
  return { toast: { tone: "danger", title: "We couldn't save your decision.", body: "Nothing changed. Try again in a minute." }, reload: false };
}

/** DESIGN.md pattern d: one queue row is one button; two lines, so nothing wraps in the narrow column. */
export function QueueRow({ action: a, selected, onSelect, when: whenText }: { action: Action; selected: boolean; onSelect: () => void; when?: string }) {
  const open = a.status === "PENDING_APPROVAL" || a.status === "ESCALATED";
  const when = whenText ?? (open ? waitingFor(a.createdAt) : a.decidedAt ? `Decided ${formatDateTime(a.decidedAt)}` : "");
  const to = [a.recipientRole, a.recipientName || a.recipientEmail].filter(Boolean).join(" · ");
  return (
    <li className="border-b border-hairline last:border-b-0">
      <button
        type="button"
        aria-current={selected ? "true" : undefined}
        onClick={onSelect}
        className={cn(
          "grid w-full cursor-pointer gap-xxs px-lg py-sm text-left hover:bg-surface-hover",
          selected && "bg-surface-selected shadow-[inset_3px_0_0_var(--color-ink)] hover:bg-surface-selected",
        )}
      >
        <span className="flex items-baseline justify-between gap-md">
          <span className="min-w-0 truncate text-body-medium">{a.applicantName}</span>
          <span className="shrink-0 text-body-sm text-ink-muted tabular-nums">{when}</span>
        </span>
        <span className="flex flex-wrap items-center justify-between gap-x-md gap-y-xs">
          <span className="min-w-0 truncate text-body-sm text-ink-muted">To {to}</span>
          <span className="flex min-w-0 flex-wrap gap-xs">
            <StatusTag status={ACTION_STATUS[a.status]} />
            {a.status === "PENDING_APPROVAL" && a.approvalReminders > 0 && (
              <StatusTag status={APPROVAL_REMINDER(a.approvalReminders, a.maxApprovalReminders)} />
            )}
          </span>
        </span>
      </button>
    </li>
  );
}

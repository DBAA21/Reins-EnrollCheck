import { useState } from "react";
import { ArrowLeft, Inbox } from "lucide-react";
import type { Action, ActionStatus } from "@/api/types";
import { useApi, useLoad } from "@/api/context";
import { ApprovalCard } from "@/components/ApprovalCard";
import { PageHeader } from "@/components/AppShell";
import { EmptyState, ErrorState, LoadingRows } from "@/components/States";
import { StatusTag } from "@/components/StatusTag";
import { useToast } from "@/components/Toast";
import { Button } from "@/components/ui/button";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { useMediaQuery } from "@/hooks/useMediaQuery";
import { ACTION_STATUS, APPROVAL_REMINDER } from "@/lib/status";
import { formatDateTime, waitingFor } from "@/lib/format";

// DESIGN.md pattern d: tabs per state; PROPOSED never appears in the queue.
const TABS: { id: string; label: string; states: ActionStatus[] }[] = [
  { id: "waiting", label: "Waiting for approval", states: ["PENDING_APPROVAL"] },
  { id: "escalated", label: "Escalated", states: ["ESCALATED"] },
  { id: "outbox", label: "Saved to outbox", states: ["APPROVED", "EXECUTED"] },
  { id: "rejected", label: "Rejected", states: ["REJECTED"] },
];

export function ApprovalsPage() {
  const api = useApi();
  const toast = useToast();
  const data = useLoad((a) => a.listApprovals(), []);
  const [tab, setTab] = useState("waiting");
  const [selected, setSelected] = useState<string | null>(null);
  const sideBySide = useMediaQuery("(min-width: 1024px)");

  if (data.state === "loading") return <><PageHeader title="Approvals" /><LoadingRows label="Loading approvals" /></>;
  if (data.state === "error")
    return (
      <>
        <PageHeader title="Approvals" />
        <ErrorState title="We couldn't load the approvals." action={<Button onClick={data.reload}>Try again</Button>} />
      </>
    );

  const all = data.data;
  const decide = async (a: Action, decision: "APPROVE" | "REJECT", reason?: string) => {
    try {
      await api.decide(a.actionId, { decision, reason });
      toast(
        decision === "APPROVE"
          ? { tone: "success", title: "Approved. The document request was saved to the outbox." }
          : { tone: "success", title: "Rejected. Nothing was saved to the outbox." },
      );
      data.reload();
    } catch {
      toast({ tone: "danger", title: "We couldn't save your decision.", body: "Nothing changed. Try again in a minute." });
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
                <div className="grid gap-xl lg:grid-cols-[minmax(420px,1fr)_minmax(520px,55%)]">
                  {showQueue && (
                    <Table>
                      <TableHeader>
                        <TableRow>
                          <TableHead>Recipient</TableHead>
                          <TableHead>For</TableHead>
                          <TableHead>Status</TableHead>
                        </TableRow>
                      </TableHeader>
                      <TableBody>
                        {list.map((a) => (
                          <TableRow key={a.actionId} aria-selected={current?.actionId === a.actionId}>
                            <TableCell>
                              <button
                                type="button"
                                className="cursor-pointer text-left underline decoration-1 underline-offset-3 hover:decoration-2"
                                aria-current={current?.actionId === a.actionId ? "true" : undefined}
                                onClick={() => setSelected(a.actionId)}
                              >
                                {a.recipientName || a.recipientEmail || a.recipientRole}
                              </button>
                              <span className="block text-body-sm text-ink-muted">{a.recipientRole}</span>
                            </TableCell>
                            <TableCell>
                              {a.applicantName}
                              <span className="block text-body-sm text-ink-muted">
                                {a.status === "PENDING_APPROVAL" || a.status === "ESCALATED"
                                  ? waitingFor(a.createdAt)
                                  : a.decidedAt
                                    ? `Decided ${formatDateTime(a.decidedAt)}`
                                    : ""}
                              </span>
                            </TableCell>
                            <TableCell>
                              <div className="flex flex-wrap gap-xs">
                                <StatusTag status={ACTION_STATUS[a.status]} />
                                {a.status === "PENDING_APPROVAL" && a.approvalReminders > 0 && (
                                  <StatusTag status={APPROVAL_REMINDER(a.approvalReminders, a.maxApprovalReminders)} />
                                )}
                              </div>
                            </TableCell>
                          </TableRow>
                        ))}
                      </TableBody>
                    </Table>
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
                      <ApprovalCard action={current} onDecide={(d, r) => decide(current, d, r)} />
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

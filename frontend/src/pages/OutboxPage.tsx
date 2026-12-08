import { useState } from "react";
import { ArrowLeft, Inbox } from "lucide-react";
import { useLoad } from "@/api/context";
import { ApprovalCard } from "@/components/ApprovalCard";
import { PageHeader } from "@/components/AppShell";
import { Notification } from "@/components/Notification";
import { EmptyState, ErrorState, LoadingRows } from "@/components/States";
import { Button } from "@/components/ui/button";
import { useMediaQuery } from "@/hooks/useMediaQuery";
import { formatDateTime } from "@/lib/format";
import { QueueRow, usePacketIssues } from "@/pages/ApprovalsPage";

// DESIGN.md pattern l: approved document requests saved to the outbox, read-only (FR-18). The notification is the
// requirement's "simulated" label, written without "send" or "sent" (pattern h).
export function OutboxPage() {
  const data = useLoad((api) => api.listOutbox(), []);
  const [selected, setSelected] = useState<string | null>(null);
  const sideBySide = useMediaQuery("(min-width: 1024px)");
  const saved = data.state === "ready" ? data.data : [];
  const shownAction = saved.find((a) => a.actionId === selected) ?? (sideBySide ? saved[0] : undefined);
  const issues = usePacketIssues(shownAction?.findingLabels?.length ? undefined : shownAction?.packetId);
  const header = (
    <PageHeader title="Outbox">
      <Notification tone="info" title="EnrollCheck doesn't email anyone yet.">
        Approved document requests are saved here so you can check them.
      </Notification>
    </PageHeader>
  );

  if (data.state === "loading") return <>{header}<LoadingRows label="Loading the outbox" /></>;
  if (data.state === "error")
    return (
      <>
        {header}
        <ErrorState title="We couldn't load the outbox." action={<Button onClick={data.reload}>Try again</Button>} />
      </>
    );
  const list = data.data;
  if (list.length === 0)
    return (
      <>
        {header}
        <EmptyState icon={Inbox} title="Nothing in the outbox yet">
          Approved document requests appear here.
        </EmptyState>
      </>
    );
  const current = list.find((a) => a.actionId === selected) ?? (sideBySide ? list[0] : undefined);
  return (
    <>
      {header}
      <div className="grid gap-xl lg:grid-cols-[minmax(360px,2fr)_minmax(0,3fr)]">
        {(sideBySide || !current) && (
          <ul aria-label="Saved document requests" className="self-start overflow-hidden rounded-lg border border-hairline">
            {list.map((a) => (
              <QueueRow
                key={a.actionId}
                action={a}
                selected={current?.actionId === a.actionId}
                onSelect={() => setSelected(a.actionId)}
                when={a.decidedAt ? `Saved ${formatDateTime(a.decidedAt)}` : ""}
              />
            ))}
          </ul>
        )}
        {current && (
          <div className="grid content-start gap-sm">
            {!sideBySide && (
              <div>
                <Button variant="ghost" type="button" onClick={() => setSelected(null)}>
                  <ArrowLeft aria-hidden="true" /> Back to the outbox
                </Button>
              </div>
            )}
            <ApprovalCard action={current} issues={issues} onDecide={async () => {}} />
          </div>
        )}
      </div>
    </>
  );
}

import { useState } from "react";
import { ListChecks } from "lucide-react";
import type { AdminPlugin } from "@/api/types";
import { useApi, useLoad } from "@/api/context";
import { EmptyState, ErrorState, LoadingRows } from "@/components/States";
import { StatusTag } from "@/components/StatusTag";
import { useToast } from "@/components/Toast";
import { Button } from "@/components/ui/button";
import { Dialog, DialogClose, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { CHECKLIST_OFF, CHECKLIST_ON } from "@/lib/status";

// DESIGN.md pattern l "Checklists" (PI-01): every installed checklist, on or off for this organization.
export function ChecklistsPage() {
  const data = useLoad((api) => api.listAdminPlugins(), []);
  const heading = (
    <div className="mb-lg grid gap-xs">
      <h2 className="text-heading-md">Checklists</h2>
      <p className="text-ink-muted">Staff can start new packets only with the checklists that are on.</p>
    </div>
  );
  if (data.state === "loading") return <>{heading}<LoadingRows rows={2} label="Loading checklists" /></>;
  if (data.state === "error")
    return (
      <>
        {heading}
        <ErrorState title="We couldn't load the checklists." action={<Button onClick={data.reload}>Try again</Button>} />
      </>
    );
  if (data.data.length === 0)
    return (
      <>
        {heading}
        <EmptyState icon={ListChecks} title="No checklists are installed">A platform admin installs them.</EmptyState>
      </>
    );
  return (
    <>
      {heading}
      <ul className="overflow-hidden rounded-lg border border-hairline">
        {data.data.map((p) => (
          <Row key={p.pluginId} plugin={p} onDone={data.reload} />
        ))}
      </ul>
    </>
  );
}

function Row({ plugin: p, onDone }: { plugin: AdminPlugin; onDone: () => void }) {
  const api = useApi();
  const toast = useToast();
  const [busy, setBusy] = useState(false);
  const [confirm, setConfirm] = useState(false);

  const set = async (enabled: boolean) => {
    if (busy) return;
    setBusy(true);
    try {
      await api.setPluginEnabled(p.pluginId, enabled);
      toast({ tone: "success", title: `${p.displayName} is ${enabled ? "on" : "off"}.` });
      setConfirm(false);
      onDone();
    } catch (e) {
      toast({ tone: "danger", title: "We couldn't change this checklist.", body: e instanceof Error ? e.message : undefined });
    } finally {
      setBusy(false);
    }
  };

  return (
    <li className="flex min-h-14 flex-wrap items-center gap-md border-b border-hairline px-lg py-sm last:border-b-0">
      <span className="min-w-0 flex-1 text-body-medium">{p.displayName}</span>
      <StatusTag status={p.enabled ? CHECKLIST_ON : CHECKLIST_OFF} />
      {p.enabled ? (
        <Dialog open={confirm} onOpenChange={setConfirm}>
          <Button variant="secondary" type="button" onClick={() => setConfirm(true)} aria-label={`Turn off ${p.displayName}`}>
            Turn off
          </Button>
          <DialogContent>
            <DialogHeader>
              <DialogTitle>Turn off {p.displayName}?</DialogTitle>
              <DialogDescription>
                Staff can't start new packets with this checklist. Existing packets, approvals and audit logs stay.
              </DialogDescription>
            </DialogHeader>
            <DialogFooter>
              <DialogClose asChild>
                <Button variant="ghost" type="button">Cancel</Button>
              </DialogClose>
              <Button variant="primary" type="button" aria-busy={busy} onClick={() => set(false)}>
                Turn off
              </Button>
            </DialogFooter>
          </DialogContent>
        </Dialog>
      ) : (
        <Button variant="secondary" type="button" aria-busy={busy} onClick={() => set(true)} aria-label={`Turn on ${p.displayName}`}>
          Turn on
        </Button>
      )}
    </li>
  );
}

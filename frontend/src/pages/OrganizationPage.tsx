import { useEffect, useId, useState } from "react";
import { Link, useParams } from "react-router";
import type { Organization, OrganizationDeletion, OrganizationUsage, PlatformPlugin } from "@/api/types";
import { useApi, useLoad } from "@/api/context";
import { ApiError } from "@/api/http-client";
import { PageHeader } from "@/components/AppShell";
import { Notification } from "@/components/Notification";
import { ErrorState, LoadingRows } from "@/components/States";
import { useToast } from "@/components/Toast";
import { Button } from "@/components/ui/button";
import { Dialog, DialogClose, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { formatDate } from "@/lib/format";
import { NotFoundPage } from "@/pages/NotFoundPage";

// DESIGN.md pattern l "Organization page": counts, usage and deletion of one organization. Never its packets,
// people or knowledge (TI-07).
const POLL_MS = 2000;
const MONTHS = 3;
const REMOVES =
  "Removes the organization with its users, packets, documents, policy documents, approvals, audit logs and files. " +
  "Everyone in it is signed out right away. This can't be undone.";

/** This UTC month and the ones before it, as YYYY-MM, newest first (usage months are UTC, DR-15). */
function lastMonths(n: number, now = new Date()) {
  return Array.from({ length: n }, (_, i) => {
    const d = new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth() - i, 1));
    return `${d.getUTCFullYear()}-${String(d.getUTCMonth() + 1).padStart(2, "0")}`;
  });
}
const monthLabel = (month: string) =>
  new Intl.DateTimeFormat("en-US", { month: "long", year: "numeric", timeZone: "UTC" }).format(new Date(`${month}-01T00:00:00Z`));
const count = (n: number) => n.toLocaleString("en-US");

export function OrganizationPage() {
  const { orgId = "" } = useParams();
  const data = useLoad(async (a) => {
    const months = lastMonths(MONTHS);
    const [orgs, plugins, deletions, ...usage] = await Promise.all([
      a.listOrganizations(), a.listPlatformPlugins(), a.listDeletions(), ...months.map((m) => a.listPlatformUsage(m)),
    ]);
    return {
      org: orgs.find((o) => o.orgId === orgId),
      plugins,
      deletion: deletions.filter((d) => d.orgId === orgId).sort((x, y) => y.requestedAt.localeCompare(x.requestedAt))[0] ?? null,
      usage: months.map((month, i) => usage[i]!.find((u) => u.orgId === orgId) ?? { month, reviews: 0, llmCalls: 0, inputTokens: 0, outputTokens: 0 }),
    };
  }, [orgId]);
  if (data.state === "loading") return <><PageHeader title="Organization" /><LoadingRows rows={4} label="Loading the organization" /></>;
  if (data.state === "error")
    return (
      <>
        <PageHeader title="Organization" />
        <ErrorState title="We couldn't load this organization." action={<Button onClick={data.reload}>Try again</Button>} />
      </>
    );
  if (!data.data.org) return <NotFoundPage />;
  return <Details {...data.data} org={data.data.org} />;
}

function Details({ org, plugins, usage, deletion }: {
  org: Organization;
  plugins: PlatformPlugin[];
  usage: Pick<OrganizationUsage, "month" | "reviews" | "llmCalls" | "inputTokens" | "outputTokens">[];
  deletion: OrganizationDeletion | null;
}) {
  const [job, setJob] = useState(deletion);
  const names = org.enabledPluginIds.map((id) => plugins.find((p) => p.pluginId === id)?.displayName ?? id).join(", ") || "None";
  return (
    <>
      <div className="pt-xl">
        <Link to="/" className="text-body-sm">Back to Organizations</Link>
      </div>
      <PageHeader title={org.name}>
        <p className="text-body-sm text-ink-muted">Created {formatDate(org.createdAt)}</p>
      </PageHeader>
      <dl className="max-w-[680px] overflow-hidden rounded-lg border border-hairline">
        <div className="flex flex-wrap justify-between gap-md border-b border-hairline px-lg py-sm">
          <dt className="text-body-medium">Users</dt>
          <dd className="tabular-nums">{count(org.userCount)}</dd>
        </div>
        <div className="flex flex-wrap justify-between gap-md px-lg py-sm">
          <dt className="text-body-medium">Checklists on</dt>
          <dd>{names}</dd>
        </div>
      </dl>

      <section aria-labelledby="usage" className="mt-xxxl grid gap-sm">
        <h2 id="usage" className="text-heading-md">Usage</h2>
        <p className="text-ink-muted">Calendar months in UTC.</p>
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Month</TableHead>
              <TableHead className="text-right">Reviews</TableHead>
              <TableHead className="text-right">Model calls</TableHead>
              <TableHead className="text-right">Input tokens</TableHead>
              <TableHead className="text-right">Output tokens</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {usage.map((u) => (
              <TableRow key={u.month}>
                <TableCell className="text-body-medium">{monthLabel(u.month)}</TableCell>
                <TableCell className="text-right tabular-nums">{count(u.reviews)}</TableCell>
                <TableCell className="text-right tabular-nums">{count(u.llmCalls)}</TableCell>
                <TableCell className="text-right tabular-nums">{count(u.inputTokens)}</TableCell>
                <TableCell className="text-right tabular-nums">{count(u.outputTokens)}</TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </section>

      <section aria-labelledby="delete" className="mt-xxxl grid max-w-[680px] gap-md">
        <h2 id="delete" className="text-heading-md">Delete organization</h2>
        {job ? (
          <DeletionStatus org={org} job={job} onChange={setJob} />
        ) : (
          <>
            <p>{REMOVES}</p>
            <div><DeleteDialog org={org} onRequested={setJob} /></div>
          </>
        )}
      </section>
    </>
  );
}

const STEPS: Record<Exclude<OrganizationDeletion["step"], "DONE">, string> = {
  DRAIN: "stopping its reviews",
  GRAPH: "removing graph data",
  FILES: "removing files",
  DATABASE: "removing records",
  VERIFY: "checking that nothing is left",
  SETTLE: "a final check",
};

function DeletionStatus({ org, job, onChange }: { org: Organization; job: OrganizationDeletion; onChange: (j: OrganizationDeletion) => void }) {
  const api = useApi();
  const [retrying, setRetrying] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const running = job.state === "QUEUED" || job.state === "RUNNING";
  useEffect(() => {
    if (!running) return;
    const t = setInterval(() => {
      api.getDeletion(job.jobId).then(onChange, () => {});
    }, POLL_MS);
    return () => clearInterval(t);
  }, [api, job.jobId, running, onChange]);

  let body;
  if (job.state === "DONE") {
    const { graph_nodes = 0, files = 0, ...rows } = job.counts;
    const records = Object.values(rows).reduce((a, b) => a + b, 0);
    body = (
      <Notification tone="success" title={`${org.name} was deleted.`}>
        <p>Removed {count(records)} records, {count(graph_nodes)} graph nodes and {count(files)} files.</p>
        <p className="mt-xs"><Link to="/">Back to Organizations</Link></p>
      </Notification>
    );
  } else if (job.state === "FAILED") {
    body = (
      <Notification
        tone="danger"
        title="The deletion stopped"
        action={
          <Button
            variant="ghost"
            type="button"
            aria-busy={retrying}
            onClick={async () => {
              if (retrying) return;
              setRetrying(true);
              setProblem(null);
              try {
                onChange(await api.retryDeletion(job.jobId));
              } catch (e) {
                setProblem(e instanceof ApiError ? e.message : "Something went wrong. Try again.");
              } finally {
                setRetrying(false);
              }
            }}
          >
            Try again
          </Button>
        }
      >
        <p>{job.lastError}</p>
        <p>The organization stays locked until the deletion finishes.</p>
        {problem && <p className="mt-xs text-danger-fg">{problem}</p>}
      </Notification>
    );
  } else {
    const steps = Object.keys(STEPS) as (keyof typeof STEPS)[];
    const step = job.step === "DONE" ? steps.length : steps.indexOf(job.step) + 1;
    const what = job.step === "DONE" ? "finishing" : STEPS[job.step];
    body = (
      <Notification tone="info" title="Deleting this organization">
        {job.state === "QUEUED" ? "Waiting to start." : `Step ${step} of ${steps.length}: ${what}.`} People in it can't sign in any more.
      </Notification>
    );
  }
  return <div aria-live="polite">{body}</div>;
}

function DeleteDialog({ org, onRequested }: { org: Organization; onRequested: (j: OrganizationDeletion) => void }) {
  const api = useApi();
  const toast = useToast();
  const id = useId();
  const [open, setOpen] = useState(false);
  const [name, setName] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  return (
    <Dialog
      open={open}
      onOpenChange={(o) => {
        setOpen(o);
        if (!o) {
          setName("");
          setError(null);
        }
      }}
    >
      <Button variant="secondary" type="button" onClick={() => setOpen(true)}>Delete organization</Button>
      <DialogContent onInteractOutside={(e) => e.preventDefault()}>
        <DialogHeader>
          <DialogTitle>Delete {org.name}?</DialogTitle>
          <DialogDescription>{REMOVES}</DialogDescription>
        </DialogHeader>
        <form
          noValidate
          className="grid gap-lg"
          onSubmit={async (ev) => {
            ev.preventDefault();
            if (busy) return;
            setBusy(true);
            setError(null);
            try {
              const job = await api.deleteOrganization(name);
              toast({ tone: "success", title: `Deleting ${org.name}.` });
              setOpen(false);
              onRequested(job);
            } catch (e) {
              setError(e instanceof ApiError ? e.message : "Something went wrong. Try again.");
              document.getElementById(`${id}-name`)?.focus();
            } finally {
              setBusy(false);
            }
          }}
        >
          <div className="grid gap-xs">
            <Label htmlFor={`${id}-name`}>Type the organization's name to confirm</Label>
            <Input
              id={`${id}-name`}
              autoComplete="off"
              value={name}
              aria-invalid={!!error || undefined}
              aria-describedby={[`${id}-help`, error && `${id}-err`].filter(Boolean).join(" ")}
              onChange={(e) => setName(e.target.value)}
            />
            <p id={`${id}-help`} className="text-body-sm-medium">{org.name}</p>
            {error && <p id={`${id}-err`} className="text-body-sm text-danger-fg">{error}</p>}
          </div>
          <DialogFooter>
            <DialogClose asChild>
              <Button variant="ghost" type="button">Cancel</Button>
            </DialogClose>
            <Button variant="danger" type="submit" aria-busy={busy}>Delete organization</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}

import { useId, useState, type ReactNode } from "react";
import { Building2, Plus } from "lucide-react";
import { Link } from "react-router";
import type { Organization, OrganizationDeletion, PlatformPlugin } from "@/api/types";
import { useApi, useLoad } from "@/api/context";
import { ApiError } from "@/api/http-client";
import { PageHeader } from "@/components/AppShell";
import { Notification } from "@/components/Notification";
import { EmptyState, ErrorState, LoadingRows } from "@/components/States";
import { StatusTag } from "@/components/StatusTag";
import { useToast } from "@/components/Toast";
import { Button } from "@/components/ui/button";
import { Dialog, DialogClose, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { formatDate } from "@/lib/format";
import { DELETION_STATUS, INGEST_STATUS } from "@/lib/status";

// DESIGN.md pattern l "Organizations": the platform admin's home (AC-03). It shows counts and names only, never an
// organization's packets or knowledge (TI-07); a name opens the Organization page (usage and deletion).
export function OrganizationsPage() {
  const data = useLoad(async (a) => {
    const [orgs, plugins, deletions] = await Promise.all([a.listOrganizations(), a.listPlatformPlugins(), a.listDeletions()]);
    return { orgs, plugins, deletions };
  }, []);
  const header = (
    <PageHeader title="Organizations" actions={data.state === "ready" && <CreateDialog onDone={data.reload} />} />
  );
  if (data.state === "loading") return <>{header}<LoadingRows label="Loading organizations" /></>;
  if (data.state === "error")
    return (
      <>
        {header}
        <ErrorState title="We couldn't load the organizations." action={<Button onClick={data.reload}>Try again</Button>} />
      </>
    );
  const { orgs, plugins, deletions } = data.data;
  const names = (ids: string[]) =>
    ids.map((id) => plugins.find((p) => p.pluginId === id)?.displayName ?? id).join(", ") || "None";
  return (
    <>
      {header}
      {orgs.length === 0 ? (
        <EmptyState icon={Building2} title="No organizations yet">Create the first one and its Org admin.</EmptyState>
      ) : (
        <OrgTable orgs={orgs} names={names} deletions={deletions} />
      )}
      <section aria-labelledby="installed" className="mt-xxxl grid gap-sm">
        <h2 id="installed" className="text-heading-md">Installed checklists</h2>
        <p className="text-ink-muted">Shared regulations are ingested outside the web app.</p>
        <ul className="overflow-hidden rounded-lg border border-hairline">
          {plugins.map((p) => <PluginRow key={p.pluginId} plugin={p} />)}
        </ul>
      </section>
    </>
  );
}

function OrgTable({ orgs, names, deletions }: { orgs: Organization[]; names: (ids: string[]) => string; deletions: OrganizationDeletion[] }) {
  // The latest deletion of each organization decides its tag; a finished one has left the list.
  const latest = (orgId: string) =>
    deletions.filter((d) => d.orgId === orgId).sort((x, y) => y.requestedAt.localeCompare(x.requestedAt))[0];
  return (
    <Table>
      <TableHeader>
        <TableRow>
          <TableHead>Name</TableHead>
          <TableHead>Users</TableHead>
          <TableHead>Checklists on</TableHead>
          <TableHead>Created</TableHead>
        </TableRow>
      </TableHeader>
      <TableBody>
        {orgs.map((o) => (
          <TableRow key={o.orgId}>
            <TableCell>
              <span className="flex flex-wrap items-center gap-sm">
                <Link to={`/organizations/${o.orgId}`} className="text-body-medium">{o.name}</Link>
                {(() => {
                  const d = latest(o.orgId);
                  return d && d.state !== "DONE" && <StatusTag status={DELETION_STATUS(d)} />;
                })()}
              </span>
            </TableCell>
            <TableCell className="tabular-nums">{o.userCount}</TableCell>
            <TableCell>{names(o.enabledPluginIds)}</TableCell>
            <TableCell className="text-body-sm text-ink-muted tabular-nums">{formatDate(o.createdAt)}</TableCell>
          </TableRow>
        ))}
      </TableBody>
    </Table>
  );
}

function PluginRow({ plugin: p }: { plugin: PlatformPlugin }) {
  return (
    <li className="flex flex-wrap items-center gap-x-md gap-y-xs border-b border-hairline px-lg py-sm last:border-b-0">
      <span className="grid min-w-0 flex-1 gap-xxs">
        <span className="text-body-medium">{p.displayName}</span>
        <span className="text-body-sm text-ink-muted">
          Version {p.version} · {p.sharedPassageCount} regulation {p.sharedPassageCount === 1 ? "passage" : "passages"}
          {p.ingest.finishedAt ? ` · Ingested ${formatDate(p.ingest.finishedAt)}` : ""}
        </span>
        {p.ingest.error && <span className="text-body-sm">{p.ingest.error}</span>}
      </span>
      <StatusTag status={INGEST_STATUS[p.ingest.status]} />
    </li>
  );
}

function CreateDialog({ onDone }: { onDone: () => void }) {
  const api = useApi();
  const toast = useToast();
  const id = useId();
  const [open, setOpen] = useState(false);
  const [v, setV] = useState({ org: "", name: "", email: "", password: "" });
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [server, setServer] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);
  const reset = () => {
    setV({ org: "", name: "", email: "", password: "" });
    setErrors({});
    setServer([]);
  };
  const field = (key: keyof typeof v, label: string, input: { type?: string; autoComplete?: string }, help?: ReactNode) => (
    <div className="grid gap-xs">
      <Label htmlFor={`${id}-${key}`}>{label}</Label>
      <Input
        id={`${id}-${key}`}
        type={input.type ?? "text"}
        autoComplete={input.autoComplete ?? "off"}
        value={v[key]}
        aria-invalid={!!errors[key] || undefined}
        aria-describedby={[help && `${id}-${key}-help`, errors[key] && `${id}-${key}-err`].filter(Boolean).join(" ") || undefined}
        onChange={(e) => setV((x) => ({ ...x, [key]: e.target.value }))}
      />
      {help && <p id={`${id}-${key}-help`} className="text-body-sm text-ink-muted">{help}</p>}
      {errors[key] && <p id={`${id}-${key}-err`} className="text-body-sm text-danger-fg">{errors[key]}</p>}
    </div>
  );
  return (
    <Dialog
      open={open}
      onOpenChange={(o) => {
        setOpen(o);
        if (!o) reset();
      }}
    >
      <Button variant="primary" type="button" onClick={() => setOpen(true)}>
        <Plus aria-hidden="true" /> Create organization
      </Button>
      <DialogContent onInteractOutside={(e) => e.preventDefault()}>
        <DialogHeader>
          <DialogTitle>Create an organization</DialogTitle>
          <DialogDescription>Its first Org admin adds everyone else.</DialogDescription>
        </DialogHeader>
        <form
          noValidate
          className="grid gap-lg"
          onSubmit={async (ev) => {
            ev.preventDefault();
            if (busy) return;
            const e: Record<string, string> = {};
            if (!v.org.trim()) e.org = "Enter the organization's name.";
            if (!v.name.trim()) e.name = "Enter a name.";
            if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(v.email.trim())) e.email = "Enter an email address like name@example.org.";
            if (v.password.length < 12) e.password = "Use at least 12 characters.";
            setErrors(e);
            setServer([]);
            if (Object.keys(e).length) {
              document.getElementById(`${id}-${Object.keys(e)[0]}`)?.focus();
              return;
            }
            setBusy(true);
            try {
              const org = await api.createOrganization({
                name: v.org.trim(),
                admin: { name: v.name.trim(), email: v.email.trim(), password: v.password },
              });
              toast({ tone: "success", title: `Created ${org.name}. ${v.name.trim()} can sign in now.` });
              setOpen(false);
              reset();
              onDone();
            } catch (err) {
              setServer(err instanceof ApiError ? err.problems : ["Something went wrong. Try again."]);
            } finally {
              setBusy(false);
            }
          }}
        >
          {server.length > 0 && <Notification tone="danger" title={server[0]!} role="alert" />}
          {field("org", "Organization name", {})}
          <fieldset className="grid gap-lg">
            <legend className="mb-xs text-heading-sm">First Org admin</legend>
            {field("name", "Name", {})}
            {field("email", "Email", { type: "email" })}
            {field("password", "Initial password", { type: "password", autoComplete: "new-password" },
              "At least 12 characters. Share it with them in person. EnrollCheck doesn't email anyone yet.")}
          </fieldset>
          <DialogFooter>
            <DialogClose asChild>
              <Button variant="ghost" type="button">Cancel</Button>
            </DialogClose>
            <Button variant="primary" type="submit" aria-busy={busy}>Create organization</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}

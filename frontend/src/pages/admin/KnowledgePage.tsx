import { useEffect, useState } from "react";
import { FilePlus, ListChecks } from "lucide-react";
import { Link } from "react-router";
import type { KnowledgeDoc, Plugin } from "@/api/types";
import { useApi, useLoad } from "@/api/context";
import { ApiError } from "@/api/http-client";
import { FileDropzone, type PickedFile } from "@/components/FileDropzone";
import { Notification } from "@/components/Notification";
import { EmptyState, ErrorState, LoadingRows } from "@/components/States";
import { StatusTag } from "@/components/StatusTag";
import { useToast } from "@/components/Toast";
import { Button } from "@/components/ui/button";
import { Dialog, DialogClose, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { fileSize, formatDate } from "@/lib/format";
import { KNOWLEDGE_STATUS } from "@/lib/status";

// DESIGN.md pattern l "Knowledge" (KL-01, KL-02): the organization's own policy documents per checklist, indexed
// in the background (DR-12). The list refreshes itself while anything is waiting or indexing.
const POLL_MS = 3000;
const ACCEPT = [".pdf", ".txt", ".md"];
const MAX_BYTES = 10 * 1024 * 1024;

export function KnowledgePage() {
  const api = useApi();
  const data = useLoad(async (a) => ({ plugins: await a.listPlugins(), docs: await a.listKnowledge() }), []);
  const [docs, setDocs] = useState<KnowledgeDoc[] | null>(null);

  // useLoad returns a new wrapper every render; depend on the loaded list itself, which only changes on a reload.
  const loaded = data.state === "ready" ? data.data.docs : null;
  useEffect(() => {
    if (loaded) setDocs(loaded);
  }, [loaded]);

  const pending = docs?.some((d) => d.status === "QUEUED" || d.status === "INDEXING") ?? false;
  useEffect(() => {
    if (!pending) return;
    const t = setInterval(() => {
      api.listKnowledge().then(setDocs, () => {});
    }, POLL_MS);
    return () => clearInterval(t);
  }, [api, pending]);

  const heading = (
    <div className="mb-lg grid gap-xs">
      <h2 className="text-heading-md">Knowledge</h2>
      <p className="max-w-[680px] text-ink-muted">
        Your own policies, handbooks and templates. Reviews with that checklist cite them as “Your policy”. Only your
        organization can use them.
      </p>
    </div>
  );
  if (data.state === "loading") return <>{heading}<LoadingRows rows={3} label="Loading policy documents" /></>;
  if (data.state === "error")
    return (
      <>
        {heading}
        <ErrorState title="We couldn't load the policy documents." action={<Button onClick={data.reload}>Try again</Button>} />
      </>
    );
  if (data.data.plugins.length === 0)
    return (
      <>
        {heading}
        <EmptyState icon={ListChecks} title="No checklists are turned on">
          Turn one on in <Link to="/admin/checklists">Admin → Checklists</Link> to add policy documents for it.
        </EmptyState>
      </>
    );
  const all = docs ?? data.data.docs;
  const refresh = () => api.listKnowledge().then(setDocs, () => {});
  return (
    <>
      {heading}
      <div className="grid gap-xxxl" aria-live="polite">
        {data.data.plugins.map((p) => (
          <Group key={p.id} plugin={p} docs={all.filter((d) => d.pluginId === p.id)} onChange={refresh} />
        ))}
      </div>
    </>
  );
}

function Group({ plugin: p, docs, onChange }: { plugin: Plugin; docs: KnowledgeDoc[]; onChange: () => void }) {
  const id = `knowledge-${p.id}`;
  return (
    <section aria-labelledby={id} className="grid gap-sm">
      <div className="flex flex-wrap items-center justify-between gap-md">
        <h3 id={id} className="text-heading-sm">{p.displayName}</h3>
        <AddDialog plugin={p} onDone={onChange} />
      </div>
      {docs.length === 0 ? (
        <p className="rounded-lg border border-hairline px-lg py-md text-ink-muted">No policy documents for this checklist yet.</p>
      ) : (
        <ul className="overflow-hidden rounded-lg border border-hairline">
          {docs.map((d) => <DocRow key={d.documentId} doc={d} onDone={onChange} />)}
        </ul>
      )}
    </section>
  );
}

function DocRow({ doc: d, onDone }: { doc: KnowledgeDoc; onDone: () => void }) {
  return (
    <li className="flex flex-wrap items-center gap-x-md gap-y-xs border-b border-hairline px-lg py-sm last:border-b-0">
      <span className="grid min-w-0 flex-1 gap-xxs">
        <span className="break-all text-body-medium">{d.fileName}</span>
        <span className="text-body-sm text-ink-muted">
          Added by {d.uploadedBy} on {formatDate(d.uploadedAt)} · {fileSize(d.sizeBytes)}
        </span>
        {d.status === "FAILED" && d.error && <span className="text-body-sm">{d.error}</span>}
      </span>
      <StatusTag status={KNOWLEDGE_STATUS(d)} />
      <RemoveDialog doc={d} onDone={onDone} />
    </li>
  );
}

function AddDialog({ plugin: p, onDone }: { plugin: Plugin; onDone: () => void }) {
  const api = useApi();
  const toast = useToast();
  const [open, setOpen] = useState(false);
  const [files, setFiles] = useState<PickedFile[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  return (
    <Dialog
      open={open}
      onOpenChange={(o) => {
        setOpen(o);
        if (!o) {
          setFiles([]);
          setError(null);
        }
      }}
    >
      <Button variant="secondary" type="button" onClick={() => setOpen(true)} aria-label={`Add policy documents to ${p.displayName}`}>
        <FilePlus aria-hidden="true" /> Add policy documents
      </Button>
      <DialogContent onInteractOutside={(e) => files.length > 0 && e.preventDefault()}>
        <DialogHeader>
          <DialogTitle>Add policy documents to {p.displayName}</DialogTitle>
          <DialogDescription>They are indexed in the background. You can leave this page while that runs.</DialogDescription>
        </DialogHeader>
        <form
          noValidate
          className="grid gap-lg"
          onSubmit={async (e) => {
            e.preventDefault();
            if (busy) return;
            if (files.length === 0) {
              setError("Add at least one document.");
              return;
            }
            setBusy(true);
            try {
              const added = await api.uploadKnowledge(p.id, files.map((f) => f.file));
              toast({ tone: "success", title: `Added ${added.length === 1 ? added[0]!.fileName : `${added.length} documents`}. Indexing has started.` });
              setOpen(false);
              setFiles([]);
              onDone();
            } catch (err) {
              setError(err instanceof ApiError ? err.message : "We couldn't add the documents. Try again.");
            } finally {
              setBusy(false);
            }
          }}
        >
          {error && <Notification tone="danger" title={error} role="alert" />}
          <FileDropzone
            accept={ACCEPT}
            maxBytes={MAX_BYTES}
            files={files}
            listLabel="Documents to add"
            onChange={(f) => {
              setFiles(f);
              if (f.length) setError(null);
            }}
            invalid={!!error}
          />
          <DialogFooter>
            <DialogClose asChild>
              <Button variant="ghost" type="button">Cancel</Button>
            </DialogClose>
            <Button variant="primary" type="submit" aria-busy={busy}>Add documents</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}

function RemoveDialog({ doc: d, onDone }: { doc: KnowledgeDoc; onDone: () => void }) {
  const api = useApi();
  const toast = useToast();
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <Button variant="ghost" type="button" onClick={() => setOpen(true)} aria-label={`Remove ${d.fileName}`}>
        Remove
      </Button>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Remove {d.fileName}?</DialogTitle>
          <DialogDescription>Reviews stop using its passages right away. Earlier issues keep their citations in the audit log.</DialogDescription>
        </DialogHeader>
        <DialogFooter>
          <DialogClose asChild>
            <Button variant="ghost" type="button">Cancel</Button>
          </DialogClose>
          <Button
            variant="primary"
            type="button"
            aria-busy={busy}
            onClick={async () => {
              if (busy) return;
              setBusy(true);
              try {
                await api.removeKnowledge(d.documentId);
                toast({ tone: "success", title: `Removed ${d.fileName}.` });
                setOpen(false);
                onDone();
              } catch (err) {
                toast({ tone: "danger", title: "We couldn't remove this document.", body: err instanceof Error ? err.message : undefined });
              } finally {
                setBusy(false);
              }
            }}
          >
            Remove
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}

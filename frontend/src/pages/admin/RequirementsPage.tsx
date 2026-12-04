import { useId, useState } from "react";
import { ListChecks, Plus } from "lucide-react";
import { Link } from "react-router";
import type { CheckView, LimitUnit, OrgPassage, Plugin, RequirementView } from "@/api/types";
import { useApi, useLoad } from "@/api/context";
import { ApiError } from "@/api/http-client";
import { Notification } from "@/components/Notification";
import { EmptyState, ErrorState, LoadingRows } from "@/components/States";
import { useToast } from "@/components/Toast";
import { Button } from "@/components/ui/button";
import { Dialog, DialogClose, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";

// DESIGN.md pattern l "Requirements" (KL-04, KL-05): add requirements or make the checklist's stricter, each change
// citing one of the organization's policy passages. The server writes every check sentence (UI-11).
const UNIT: Record<LimitUnit, [string, string]> = { days: ["day", "days"], businessDays: ["business day", "business days"], months: ["month", "months"] };
const unitWord = (n: number, u: LimitUnit) => `${n} ${UNIT[u][n === 1 ? 0 : 1]}`;
const select = "min-h-11 w-full rounded-md border border-border-control bg-canvas px-[14px] text-body aria-invalid:border-2 aria-invalid:border-danger-fg";

export function RequirementsPage() {
  const data = useLoad(async (a) => ({ groups: await a.listRequirements(), plugins: await a.listPlugins() }), []);
  const heading = (
    <div className="mb-lg grid gap-xs">
      <h2 className="text-heading-md">Requirements</h2>
      <p className="max-w-[680px] text-ink-muted">
        Your organization can add requirements or make the checklist's stricter, never looser. Each change cites one of
        your own policy passages.
      </p>
    </div>
  );
  if (data.state === "loading") return <>{heading}<LoadingRows rows={4} label="Loading requirements" /></>;
  if (data.state === "error")
    return (
      <>
        {heading}
        <ErrorState title="We couldn't load the requirements." action={<Button onClick={data.reload}>Try again</Button>} />
      </>
    );
  const { groups, plugins } = data.data;
  if (groups.length === 0)
    return (
      <>
        {heading}
        <EmptyState icon={ListChecks} title="No checklists are turned on">
          Turn one on in <Link to="/admin/checklists">Admin → Checklists</Link> first.
        </EmptyState>
      </>
    );
  return (
    <>
      {heading}
      <div className="grid gap-xxxl">
        {groups.map((g) => {
          const plugin = plugins.find((p) => p.id === g.pluginId);
          if (!plugin) return null;
          const id = `req-${g.pluginId}`;
          return (
            <section key={g.pluginId} aria-labelledby={id} className="grid gap-sm">
              <div className="flex flex-wrap items-center justify-between gap-md">
                <h3 id={id} className="text-heading-sm">{plugin.displayName}</h3>
                <ChangeDialog mode="add" plugin={plugin} onDone={data.reload} />
              </div>
              <ul className="overflow-hidden rounded-lg border border-hairline">
                {g.requirements.map((r) => <RequirementRow key={r.requirementId} plugin={plugin} req={r} onDone={data.reload} />)}
              </ul>
            </section>
          );
        })}
      </div>
    </>
  );
}

function RequirementRow({ plugin, req: r, onDone }: { plugin: Plugin; req: RequirementView; onDone: () => void }) {
  return (
    <li className="grid gap-xs border-b border-hairline px-lg py-md last:border-b-0">
      <div className="flex flex-wrap items-start justify-between gap-md">
        <span className="min-w-0 flex-1 text-body-medium">
          {r.requirementId} · {r.description}
        </span>
        {r.origin === "ORG" && r.overrideId && (
          <UndoDialog overrideId={r.overrideId} title={`Remove ${r.requirementId}?`} label="Remove" action="Remove requirement"
            body="Reviews stop checking it right away. Earlier issues stay in their audit logs." done={`Removed ${r.requirementId}.`} onDone={onDone} />
        )}
      </div>
      <ul className="grid gap-xxs text-body-sm">
        {r.checks.map((c, i) => <CheckLine key={i} plugin={plugin} req={r} check={c} index={i} onDone={onDone} />)}
      </ul>
      <p className="text-body-sm text-ink-muted">
        {r.origin === "ORG" ? "Added by your organization" : "From the checklist"} · Document: {r.documentType.label}
      </p>
    </li>
  );
}

function CheckLine({ plugin, req, check: c, index, onDone }: { plugin: Plugin; req: RequirementView; check: CheckView; index: number; onDone: () => void }) {
  const tightened = c.limit && c.limit.value < c.limit.pluginValue;
  return (
    <li className="flex flex-wrap items-center gap-x-sm gap-y-xxs">
      <span>
        {c.summary}
        {tightened && <span className="text-ink-muted"> (checklist: {unitWord(c.limit!.pluginValue, c.limit!.unit)}) · Based on your policy</span>}
      </span>
      {c.limit && !tightened && <ChangeDialog mode="tighten" plugin={plugin} req={req} check={c} index={index} onDone={onDone} />}
      {tightened && c.limit!.overrideId && (
        <UndoDialog overrideId={c.limit!.overrideId} title={`Undo the stricter ${req.requirementId}?`} label="Undo" action="Undo"
          body={`The checklist's own value (${unitWord(c.limit!.pluginValue, c.limit!.unit)}) applies again to new reviews.`}
          done={`${req.requirementId} uses the checklist's value again.`} onDone={onDone} />
      )}
    </li>
  );
}

function ChangeDialog(
  props:
    | { mode: "add"; plugin: Plugin; onDone: () => void }
    | { mode: "tighten"; plugin: Plugin; req: RequirementView; check: CheckView; index: number; onDone: () => void },
) {
  const api = useApi();
  const toast = useToast();
  const id = useId();
  const [open, setOpen] = useState(false);
  const passages = useLoad((a) => (open ? a.listPolicyPassages(props.plugin.id) : Promise.resolve<OrgPassage[]>([])), [open, props.plugin.id]);
  const [value, setValue] = useState("");
  const [description, setDescription] = useState("");
  const [docType, setDocType] = useState("");
  const [chunk, setChunk] = useState("");
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [server, setServer] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const limit = props.mode === "tighten" ? props.check.limit! : null;
  const title = props.mode === "add" ? `Add a requirement to ${props.plugin.displayName}` : `Make ${props.req.requirementId} stricter`;
  const reset = () => { setValue(""); setDescription(""); setDocType(""); setChunk(""); setErrors({}); setServer(null); };
  const err = (k: string) => (errors[k] ? `${id}-${k}-err` : undefined);

  function validate() {
    const e: Record<string, string> = {};
    if (limit) {
      const n = Number(value);
      if (!Number.isInteger(n) || n <= 0 || n >= limit.pluginValue)
        e.value = `Enter a number lower than ${limit.pluginValue}. Organizations can only make requirements stricter.`;
    } else {
      if (!description.trim()) e.description = "Describe the requirement.";
      if (!docType) e.docType = "Choose a document type.";
    }
    if (!chunk) e.chunk = "Choose the policy passage this change is based on.";
    return e;
  }

  const ready = passages.state === "ready" ? passages.data : null;
  return (
    <Dialog open={open} onOpenChange={(o) => { setOpen(o); if (!o) reset(); }}>
      {props.mode === "add" ? (
        <Button variant="secondary" type="button" onClick={() => setOpen(true)} aria-label={`Add a requirement to ${props.plugin.displayName}`}>
          <Plus aria-hidden="true" /> Add a requirement
        </Button>
      ) : (
        <Button variant="ghost" type="button" onClick={() => setOpen(true)} aria-label={`Make ${props.req.requirementId} stricter`}>
          Make stricter
        </Button>
      )}
      <DialogContent onInteractOutside={(e) => e.preventDefault()}>
        <DialogHeader>
          <DialogTitle>{title}</DialogTitle>
          <DialogDescription>
            {props.mode === "add" ? "A document of this type must then be on file in every new review." : props.check.summary}
          </DialogDescription>
        </DialogHeader>
        {passages.state === "loading" ? (
          <LoadingRows rows={2} label="Loading your policy passages" />
        ) : ready && ready.length === 0 ? (
          <>
            <Notification tone="info" title="Add a policy document first">
              Add a policy document in <Link to="/admin/knowledge">Admin → Knowledge</Link> first, so this change can cite it.
            </Notification>
            <DialogFooter>
              <DialogClose asChild><Button variant="ghost" type="button">Close</Button></DialogClose>
            </DialogFooter>
          </>
        ) : (
          <form
            noValidate
            className="grid gap-lg"
            onSubmit={async (ev) => {
              ev.preventDefault();
              if (busy) return;
              const e = validate();
              setErrors(e);
              setServer(null);
              if (Object.keys(e).length) {
                document.getElementById(`${id}-${Object.keys(e)[0]}`)?.focus();
                return;
              }
              setBusy(true);
              try {
                if (props.mode === "tighten") {
                  await api.changeRequirement({ type: "TIGHTEN", pluginId: props.plugin.id, requirementId: props.req.requirementId, checkIndex: props.index, value: Number(value), policyChunkId: chunk });
                  toast({ tone: "success", title: `${props.req.requirementId} is stricter for new reviews.` });
                } else {
                  await api.changeRequirement({ type: "ADD", pluginId: props.plugin.id, description: description.trim(), documentType: docType, policyChunkId: chunk });
                  toast({ tone: "success", title: "Requirement added. New reviews check it." });
                }
                setOpen(false);
                reset();
                props.onDone();
              } catch (x) {
                setServer(x instanceof ApiError ? x.message : "Something went wrong. Try again.");
              } finally {
                setBusy(false);
              }
            }}
          >
            {server && <Notification tone="danger" title={server} role="alert" />}
            {limit ? (
              <div className="grid gap-xs">
                <Label htmlFor={`${id}-value`}>
                  {props.mode === "tighten" && props.check.kind === "deadline" ? "Within" : "Valid for"} ({UNIT[limit.unit][1]})
                </Label>
                <Input id={`${id}-value`} type="number" inputMode="numeric" min={1} max={limit.pluginValue - 1} value={value}
                  className="max-w-[160px]" aria-invalid={!!errors.value || undefined}
                  aria-describedby={[`${id}-value-help`, err("value")].filter(Boolean).join(" ")}
                  onChange={(e) => setValue(e.target.value)} />
                <p id={`${id}-value-help`} className="text-body-sm text-ink-muted">
                  The checklist allows {unitWord(limit.pluginValue, limit.unit)}. Enter a lower number.
                </p>
                {errors.value && <p id={err("value")} className="text-body-sm text-danger-fg">{errors.value}</p>}
              </div>
            ) : (
              <>
                <div className="grid gap-xs">
                  <Label htmlFor={`${id}-description`}>Description</Label>
                  <Input id={`${id}-description`} value={description} aria-invalid={!!errors.description || undefined}
                    aria-describedby={err("description")} onChange={(e) => setDescription(e.target.value)} />
                  {errors.description && <p id={err("description")} className="text-body-sm text-danger-fg">{errors.description}</p>}
                </div>
                <div className="grid gap-xs">
                  <Label htmlFor={`${id}-docType`}>Document type</Label>
                  <select id={`${id}-docType`} value={docType} className={select} aria-invalid={!!errors.docType || undefined}
                    aria-describedby={err("docType")} onChange={(e) => setDocType(e.target.value)}>
                    <option value="">Choose…</option>
                    {props.plugin.documentTypes.map((t) => <option key={t.id} value={t.id}>{t.label}</option>)}
                  </select>
                  {errors.docType && <p id={err("docType")} className="text-body-sm text-danger-fg">{errors.docType}</p>}
                </div>
              </>
            )}
            <div className="grid gap-xs">
              <Label htmlFor={`${id}-chunk`}>Your policy passage</Label>
              <select id={`${id}-chunk`} value={chunk} className={select} aria-invalid={!!errors.chunk || undefined}
                aria-describedby={[`${id}-chunk-help`, err("chunk")].filter(Boolean).join(" ")} onChange={(e) => setChunk(e.target.value)}>
                <option value="">Choose…</option>
                {ready?.map((p) => <option key={p.chunkId} value={p.chunkId}>{p.sectionLabel} ({p.fileName})</option>)}
              </select>
              <p id={`${id}-chunk-help`} className="text-body-sm text-ink-muted">
                {ready?.find((p) => p.chunkId === chunk)?.preview ?? "Issues from this change cite it as “Your policy”."}
              </p>
              {errors.chunk && <p id={err("chunk")} className="text-body-sm text-danger-fg">{errors.chunk}</p>}
            </div>
            <DialogFooter>
              <DialogClose asChild><Button variant="ghost" type="button">Cancel</Button></DialogClose>
              <Button variant="primary" type="submit" aria-busy={busy}>{props.mode === "add" ? "Add requirement" : "Make stricter"}</Button>
            </DialogFooter>
          </form>
        )}
      </DialogContent>
    </Dialog>
  );
}

function UndoDialog({ overrideId, title, label, action, body, done, onDone }: {
  overrideId: string; title: string; label: string; action: string; body: string; done: string; onDone: () => void;
}) {
  const api = useApi();
  const toast = useToast();
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <Button variant="ghost" type="button" onClick={() => setOpen(true)} aria-label={title.replace(/\?$/, "")}>{label}</Button>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>{title}</DialogTitle>
          <DialogDescription>{body}</DialogDescription>
        </DialogHeader>
        <DialogFooter>
          <DialogClose asChild><Button variant="ghost" type="button">Cancel</Button></DialogClose>
          <Button variant="primary" type="button" aria-busy={busy} onClick={async () => {
            if (busy) return;
            setBusy(true);
            try {
              await api.removeRequirementChange(overrideId);
              toast({ tone: "success", title: done });
              setOpen(false);
              onDone();
            } catch (e) {
              toast({ tone: "danger", title: "We couldn't change this requirement.", body: e instanceof Error ? e.message : undefined });
            } finally {
              setBusy(false);
            }
          }}>{action}</Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}

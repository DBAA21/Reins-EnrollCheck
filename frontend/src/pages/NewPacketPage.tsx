import { useEffect, useRef, useState } from "react";
import { ListChecks } from "lucide-react";
import { useNavigate } from "react-router";
import type { Plugin, ReviewPhase } from "@/api/types";
import { useApi, useLoad } from "@/api/context";
import { ApiError } from "@/api/http-client";
import { PageHeader, useActivePlugin } from "@/components/AppShell";
import { FileDropzone, type PickedFile } from "@/components/FileDropzone";
import { Notification } from "@/components/Notification";
import { ReviewProgress, resultsDelay } from "@/components/ReviewProgress";
import { EmptyState, ErrorState, LoadingRows } from "@/components/States";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { RadioGroup, RadioGroupItem } from "@/components/ui/radio-group";

// DESIGN.md Iteration Guide "New packet": choose the checklist, fill the form built from the plugin's applicant
// fields (UI-01), add files (UI-02, UI-03), start the review, then follow its progress in plain words (UI-04).
export function NewPacketPage() {
  const plugins = useLoad((api) => api.listPlugins(), []);
  if (plugins.state === "loading") return <><PageHeader title="New packet" /><LoadingRows rows={3} label="Loading checklists" /></>;
  if (plugins.state === "error")
    return (
      <>
        <PageHeader title="New packet" />
        <ErrorState title="We couldn't load the checklists." action={<Button onClick={plugins.reload}>Try again</Button>} />
      </>
    );
  if (plugins.data.length === 0)
    return (
      <>
        <PageHeader title="New packet" />
        <EmptyState icon={ListChecks} title="No checklists are turned on">
          An Org admin can turn them on in Admin → Checklists.
        </EmptyState>
      </>
    );
  return <NewPacketForm plugins={plugins.data} />;
}

type Errors = Record<string, string>;

function NewPacketForm({ plugins }: { plugins: Plugin[] }) {
  const api = useApi();
  const navigate = useNavigate();
  const [pluginId, setPluginId] = useState("");
  const [values, setValues] = useState<Record<string, string>>({});
  const [files, setFiles] = useState<PickedFile[]>([]);
  const [errors, setErrors] = useState<Errors>({});
  const [submitting, setSubmitting] = useState(false);
  const [started, setStarted] = useState<{ packetId: string; at: string } | null>(null);
  const [phase, setPhase] = useState<ReviewPhase>("READING");
  const [finished, setFinished] = useState(false);
  const summaryRef = useRef<HTMLDivElement>(null);
  const plugin = plugins.find((p) => p.id === pluginId) ?? null;
  useActivePlugin(plugin);

  useEffect(() => {
    if (!started) return;
    let timer: ReturnType<typeof setTimeout> | undefined;
    let leaving = false;
    const stop = api.watchReview(started.packetId, (p) => {
      setPhase(p);
      // From PREPARING on, the packet page takes over: a review that asks for approval waits there, not in DONE.
      if ((p === "PREPARING" || p === "DONE" || p === "FAILED") && !leaving) {
        leaving = true;
        const open = () => navigate(`/packets/${started.packetId}`);
        // UI-04: a quick review keeps its checked steps on screen for a moment; a slow one opens right away.
        const wait = resultsDelay(Date.parse(started.at), Date.now(), p);
        if (wait === 0) open();
        else {
          setFinished(true);
          timer = setTimeout(open, wait);
        }
      }
    });
    return () => {
      stop();
      clearTimeout(timer);
    };
  }, [api, navigate, started]);

  function validate(): Errors {
    const e: Errors = {};
    if (!plugin) e.plugin = "Choose a checklist.";
    for (const f of plugin?.applicantFields ?? []) {
      const v = (values[f.id] ?? "").trim();
      if (f.required && !v) e[f.id] = `Enter the ${f.label.toLowerCase()}.`;
      else if (v && f.type === "email" && !/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(v)) e[f.id] = "Enter an email address like name@example.org.";
    }
    if (files.length === 0) e.files = "Add at least one document.";
    return e;
  }

  if (started) {
    return (
      <>
        <PageHeader title="New packet" />
        <ReviewProgress phase={phase} startedAt={started.at} finished={finished} />
      </>
    );
  }

  const fieldError = (id: string) => errors[id];
  const errorList = Object.entries(errors).filter(([, msg]) => msg);

  return (
    <>
      <PageHeader title="New packet" />
      <form
        noValidate
        className="grid max-w-[680px] gap-xxxl"
        onSubmit={async (ev) => {
          ev.preventDefault();
          const e = validate();
          setErrors(e);
          if (Object.keys(e).length) {
            requestAnimationFrame(() => summaryRef.current?.focus());
            return;
          }
          setSubmitting(true);
          try {
            const { packetId } = await api.createPacket({
              pluginId,
              applicant: values,
              files: files.map((f) => f.file),
              documentTypes: Object.fromEntries(files.map((f) => [f.file.name, f.typeId])),
            });
            setStarted({ packetId, at: new Date().toISOString() });
          } catch (err) {
            // The server's own checks (file type and size, form values) come back as plain sentences.
            const problems = err instanceof ApiError ? err.problems : ["We couldn't start the review. Try again."];
            setErrors(Object.fromEntries(problems.map((m, i) => [`server-${i}`, m])));
            requestAnimationFrame(() => summaryRef.current?.focus());
          } finally {
            setSubmitting(false);
          }
        }}
      >
        {errorList.length > 0 && (
          <div ref={summaryRef} tabIndex={-1} className="outline-none">
            <Notification tone="danger" title={`Fix ${errorList.length === 1 ? "1 thing" : `${errorList.length} things`} before starting the review`} role="alert">
              <ul className="list-disc pl-lg">
                {errorList.map(([id, msg]) => (
                  <li key={id}>
                    {id.startsWith("server-") ? msg : <a href={`#field-${id}`}>{msg}</a>}
                  </li>
                ))}
              </ul>
            </Notification>
          </div>
        )}

        <fieldset className="grid gap-md">
          <legend className="mb-md text-heading-md">1. Choose the checklist</legend>
          <RadioGroup
            id="field-plugin"
            value={pluginId}
            onValueChange={(v) => {
              setPluginId(v);
              setValues({});
              setErrors((e) => ({ ...e, plugin: "" }));
            }}
            aria-invalid={!!fieldError("plugin") || undefined}
            aria-describedby={fieldError("plugin") ? "err-plugin" : undefined}
            className="overflow-hidden rounded-lg border border-hairline"
          >
            {plugins.map((p) => (
              <label key={p.id} htmlFor={`plugin-${p.id}`} className="flex min-h-14 cursor-pointer items-center gap-md border-b border-hairline px-lg py-sm last:border-b-0 hover:bg-surface-hover has-[[data-state=checked]]:bg-surface-selected">
                <RadioGroupItem value={p.id} id={`plugin-${p.id}`} />
                <span className="text-body-medium">{p.displayName}</span>
              </label>
            ))}
          </RadioGroup>
          {fieldError("plugin") && <p id="err-plugin" className="text-body-sm text-danger-fg">{fieldError("plugin")}</p>}
        </fieldset>

        {plugin && (
          <fieldset className="grid gap-lg">
            <legend className="mb-md text-heading-md">2. About the applicant</legend>
            {plugin.applicantFields.map((f) => {
              const id = `field-${f.id}`;
              const err = fieldError(f.id);
              const common = {
                id,
                value: values[f.id] ?? "",
                "aria-invalid": err ? true : undefined,
                "aria-describedby": err ? `err-${f.id}` : undefined,
                onBlur: () => {
                  const v = (values[f.id] ?? "").trim();
                  setErrors((e) => ({ ...e, [f.id]: f.required && !v ? `Enter the ${f.label.toLowerCase()}.` : "" }));
                },
              };
              return (
                <div key={f.id} className="grid gap-xs">
                  <Label htmlFor={id}>
                    {f.label} {f.required ? "" : "(optional)"}
                  </Label>
                  {f.type === "choice" ? (
                    <select
                      {...common}
                      onChange={(e) => setValues((v) => ({ ...v, [f.id]: e.target.value }))}
                      className="min-h-11 w-full rounded-md border border-border-control bg-canvas px-[14px] text-body aria-invalid:border-2 aria-invalid:border-danger-fg"
                    >
                      <option value="">Choose…</option>
                      {f.options?.map((o) => (
                        <option key={o.value} value={o.value}>{o.label}</option>
                      ))}
                    </select>
                  ) : (
                    <Input
                      {...common}
                      type={f.type === "date" ? "date" : f.type === "email" ? "email" : "text"}
                      autoComplete="off"
                      onChange={(e) => setValues((v) => ({ ...v, [f.id]: e.target.value }))}
                    />
                  )}
                  {err && <p id={`err-${f.id}`} className="text-body-sm text-danger-fg">{err}</p>}
                </div>
              );
            })}
          </fieldset>
        )}

        {plugin && (
          <fieldset className="grid gap-md" id="field-files">
            <legend className="mb-md text-heading-md">3. Add the documents</legend>
            <FileDropzone
              accept={plugin.upload.accept}
              maxBytes={plugin.upload.maxBytes}
              documentTypes={plugin.documentTypes}
              files={files}
              onChange={(f) => {
                setFiles(f);
                if (f.length) setErrors((e) => ({ ...e, files: "" }));
              }}
              invalid={!!fieldError("files")}
              describedBy={fieldError("files") ? "err-files" : undefined}
            />
            {fieldError("files") && <p id="err-files" className="text-body-sm text-danger-fg">{fieldError("files")}</p>}
          </fieldset>
        )}

        <div>
          <Button variant="primary" type="submit" aria-busy={submitting}>
            Start review
          </Button>
        </div>
      </form>
    </>
  );
}

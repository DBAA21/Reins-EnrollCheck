import { useId, useState } from "react";
import type { ConnectionInput, ConnectionTest, ModelConnection, ModelConnections, ModelProvider, ModelRole } from "@/api/types";
import { useApi, useLoad } from "@/api/context";
import { ApiError } from "@/api/http-client";
import { Notification } from "@/components/Notification";
import { ErrorState, LoadingRows } from "@/components/States";
import { useToast } from "@/components/Toast";
import { Button } from "@/components/ui/button";
import { Dialog, DialogClose, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { RadioGroup, RadioGroupItem } from "@/components/ui/radio-group";
import { formatDate } from "@/lib/format";

// DESIGN.md pattern l "Model connection" (LM-03, LM-05 to LM-08). The API key is write-only: the page never
// receives it, only whether one is saved.
const ROLE: Record<ModelRole, string> = { REVIEWER: "Reviewer", JUDGE: "Second check" };
const PROVIDER: Record<ModelProvider, string> = { ANTHROPIC: "Anthropic", OPENAI_COMPATIBLE: "OpenAI-compatible" };

export function ModelConnectionPage() {
  const data = useLoad((a) => a.getModelConnections(), []);
  const heading = (
    <div className="mb-lg grid gap-xs">
      <h2 className="text-heading-md">Model connection</h2>
      <p className="max-w-[680px] text-ink-muted">
        Each part of the review uses the platform's model unless you connect your own. Your packets go only to the model
        shown here.
      </p>
    </div>
  );
  if (data.state === "loading") return <>{heading}<LoadingRows rows={2} label="Loading model connections" /></>;
  if (data.state === "error")
    return <>{heading}<ErrorState title="We couldn't load the model connections." action={<Button onClick={data.reload}>Try again</Button>} /></>;
  return (
    <>
      {heading}
      <div className="grid gap-xxl">
        {data.data.roles.map((r) => (
          <RoleCard key={r.role} role={r.role} connection={r.connection} platform={data.data.platformDefault} onDone={data.reload} />
        ))}
      </div>
    </>
  );
}

function RoleCard({ role, connection: c, platform, onDone }: {
  role: ModelRole; connection: ModelConnection | null; platform: ModelConnections["platformDefault"]; onDone: () => void;
}) {
  const id = `model-${role}`;
  const caps = c && [c.capabilities.toolCalling && "Tool calling", c.capabilities.jsonSchemaOutput && "JSON output"].filter(Boolean).join(" · ");
  return (
    <section aria-labelledby={id} className="grid gap-sm">
      <h3 id={id} className="text-heading-sm">{ROLE[role]}</h3>
      <div className="flex flex-wrap items-start gap-md rounded-lg border border-hairline px-lg py-md">
        {c ? (
          <>
            <dl className="grid min-w-0 flex-1 grid-cols-[max-content_minmax(0,1fr)] gap-x-md gap-y-xxs">
              <dt className="text-ink-muted">Provider</dt><dd>{PROVIDER[c.provider]}</dd>
              <dt className="text-ink-muted">Model ID</dt><dd className="break-all">{c.modelId}</dd>
              {c.baseUrl && (<><dt className="text-ink-muted">Base URL</dt><dd className="break-all">{c.baseUrl}</dd></>)}
              <dt className="text-ink-muted">API key</dt><dd>{c.keySet ? "API key saved" : "No API key"}</dd>
              <dt className="text-ink-muted">Last test</dt><dd>{caps || "No capabilities"} · Tested {formatDate(c.testedAt)}</dd>
            </dl>
            <div className="flex flex-wrap gap-xs">
              <ConnectDialog role={role} saved={c} onDone={onDone} />
              <UseDefault role={role} onDone={onDone} />
            </div>
          </>
        ) : (
          <>
            <p className="min-w-0 flex-1 self-center">
              Uses the platform default: {PROVIDER[platform.provider]} <span className="break-all">{platform.modelId}</span>
            </p>
            <ConnectDialog role={role} saved={null} onDone={onDone} />
          </>
        )}
      </div>
    </section>
  );
}

function ConnectDialog({ role, saved, onDone }: { role: ModelRole; saved: ModelConnection | null; onDone: () => void }) {
  const api = useApi();
  const toast = useToast();
  const id = useId();
  const [open, setOpen] = useState(false);
  const blank = (): ConnectionInput => ({ provider: saved?.provider ?? "ANTHROPIC", baseUrl: saved?.baseUrl ?? "", modelId: saved?.modelId ?? "", apiKey: "" });
  const [v, setV] = useState<ConnectionInput>(blank);
  const [test, setTest] = useState<{ result: ConnectionTest; of: string } | null>(null);
  const [needTest, setNeedTest] = useState(false);
  const [server, setServer] = useState<string[]>([]);
  const [busy, setBusy] = useState<"test" | "save" | null>(null);
  const key = JSON.stringify(v);
  const passed = test?.result.ok && test.of === key;
  // The saved key can be reused only for the same provider and address; otherwise the server asks for it again.
  const sameTarget = !!saved && saved.provider === v.provider &&
    (v.provider !== "OPENAI_COMPATIBLE" || (saved.baseUrl ?? "") === (v.baseUrl ?? "").trim());
  const keyKept = !!saved?.keySet && sameTarget;
  const keyMissing = !keyKept && !v.apiKey;
  const input = (): ConnectionInput => ({
    provider: v.provider,
    modelId: v.modelId.trim(),
    ...(v.provider === "OPENAI_COMPATIBLE" ? { baseUrl: v.baseUrl?.trim() } : {}),
    ...(v.apiKey ? { apiKey: v.apiKey } : {}),
  });
  const set = (patch: Partial<ConnectionInput>) => { setV((x) => ({ ...x, ...patch })); setNeedTest(false); };
  const keyHelp = saved?.keySet ? "Enter the API key again: the provider or base URL changed." : "Enter the API key.";

  return (
    <Dialog open={open} onOpenChange={(o) => { setOpen(o); if (!o) { setV(blank()); setTest(null); setNeedTest(false); setServer([]); } }}>
      <Button variant={saved ? "ghost" : "secondary"} type="button" onClick={() => setOpen(true)}
        aria-label={saved ? `Edit the ${ROLE[role]} connection` : `Connect your own model for ${ROLE[role]}`}>
        {saved ? "Edit" : "Connect your own model"}
      </Button>
      <DialogContent onInteractOutside={(e) => e.preventDefault()}>
        <DialogHeader>
          <DialogTitle>{saved ? `Edit the ${ROLE[role]} connection` : `Connect a model for ${ROLE[role]}`}</DialogTitle>
          <DialogDescription>Test the connection before saving. The key is stored encrypted and never shown again.</DialogDescription>
        </DialogHeader>
        <form
          noValidate
          className="grid gap-lg"
          onSubmit={async (ev) => {
            ev.preventDefault();
            if (busy) return;
            if (keyMissing) { setNeedTest(false); setServer([keyHelp]); document.getElementById(`${id}-key`)?.focus(); return; }
            if (!passed) { setNeedTest(true); return; }
            setBusy("save");
            setServer([]);
            try {
              await api.saveModelConnection(role, input());
              toast({ tone: "success", title: `${ROLE[role]} now uses ${v.modelId.trim()}.` });
              setOpen(false);
              onDone();
            } catch (x) {
              setServer(x instanceof ApiError ? x.problems : ["Something went wrong. Try again."]);
            } finally {
              setBusy(null);
            }
          }}
        >
          {server.length > 0 && <Notification tone="danger" title={server[0]!} role="alert" />}
          <fieldset className="grid gap-xs">
            <legend className="mb-xs text-body-medium">Provider</legend>
            <RadioGroup value={v.provider} onValueChange={(p) => set({ provider: p as ModelProvider })} className="grid gap-xxs">
              {(Object.keys(PROVIDER) as ModelProvider[]).map((p) => (
                <label key={p} htmlFor={`${id}-${p}`} className="flex min-h-11 cursor-pointer items-center gap-sm">
                  <RadioGroupItem value={p} id={`${id}-${p}`} /> {PROVIDER[p]}
                </label>
              ))}
            </RadioGroup>
          </fieldset>
          {v.provider === "OPENAI_COMPATIBLE" && (
            <div className="grid gap-xs">
              <Label htmlFor={`${id}-url`}>Base URL</Label>
              <Input id={`${id}-url`} type="url" value={v.baseUrl ?? ""} autoComplete="off" aria-describedby={`${id}-url-help`}
                onChange={(e) => set({ baseUrl: e.target.value })} />
              <p id={`${id}-url-help`} className="text-body-sm text-ink-muted">Must start with https://.</p>
            </div>
          )}
          <div className="grid gap-xs">
            <Label htmlFor={`${id}-model`}>Model ID</Label>
            <Input id={`${id}-model`} value={v.modelId} autoComplete="off" onChange={(e) => set({ modelId: e.target.value })} />
          </div>
          <div className="grid gap-xs">
            <Label htmlFor={`${id}-key`}>API key</Label>
            <Input id={`${id}-key`} type="password" value={v.apiKey ?? ""} autoComplete="off"
              aria-describedby={saved?.keySet ? `${id}-key-help` : undefined} onChange={(e) => set({ apiKey: e.target.value })} />
            {saved?.keySet && (
              <p id={`${id}-key-help`} className="text-body-sm text-ink-muted">
                {keyKept ? "Leave empty to keep the saved key." : keyHelp}
              </p>
            )}
          </div>
          <div aria-live="polite">
            {test && test.of === key && (test.result.ok ? (
              <Notification tone="success" title="The model answered a tool call and returned valid JSON." />
            ) : (
              <Notification tone="danger" title="The connection test didn't pass.">
                <ul className="list-disc pl-lg">{test.result.problems.map((p) => <li key={p}>{p}</li>)}</ul>
              </Notification>
            ))}
          </div>
          <DialogFooter className="items-center">
            {needTest && !passed && <p className="mr-auto text-body-sm text-danger-fg" role="alert">Test the connection first.</p>}
            <Button variant="secondary" type="button" aria-busy={busy === "test"} onClick={async () => {
              if (busy) return;
              if (keyMissing) { setServer([keyHelp]); document.getElementById(`${id}-key`)?.focus(); return; }
              setServer([]);
              setBusy("test");
              setNeedTest(false);
              try {
                setTest({ result: await api.testModelConnection(role, input()), of: key });
              } catch (x) {
                setTest({ result: { ok: false, capabilities: { toolCalling: false, jsonSchemaOutput: false, samplingParams: false }, problems: [x instanceof Error ? x.message : "The test didn't run. Try again."] }, of: key });
              } finally {
                setBusy(null);
              }
            }}>Test connection</Button>
            <DialogClose asChild><Button variant="ghost" type="button">Cancel</Button></DialogClose>
            <Button variant="primary" type="submit" aria-busy={busy === "save"}>Save connection</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}

function UseDefault({ role, onDone }: { role: ModelRole; onDone: () => void }) {
  const api = useApi();
  const toast = useToast();
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <Button variant="ghost" type="button" onClick={() => setOpen(true)} aria-label={`Use the platform default for ${ROLE[role]}`}>
        Use the platform default
      </Button>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Use the platform default for {ROLE[role]}?</DialogTitle>
          <DialogDescription>Your connection and its saved key are deleted. New reviews use the platform's model.</DialogDescription>
        </DialogHeader>
        <DialogFooter>
          <DialogClose asChild><Button variant="ghost" type="button">Cancel</Button></DialogClose>
          <Button variant="primary" type="button" aria-busy={busy} onClick={async () => {
            if (busy) return;
            setBusy(true);
            try {
              await api.removeModelConnection(role);
              toast({ tone: "success", title: `${ROLE[role]} uses the platform default again.` });
              setOpen(false);
              onDone();
            } catch (e) {
              toast({ tone: "danger", title: "We couldn't change the connection.", body: e instanceof Error ? e.message : undefined });
            } finally {
              setBusy(false);
            }
          }}>Use the platform default</Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}

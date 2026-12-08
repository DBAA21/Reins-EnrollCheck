import { useEffect, useId, useState } from "react";
import type { OrgSettings } from "@/api/types";
import { useApi, useLoad } from "@/api/context";
import { ApiError } from "@/api/http-client";
import { Notification } from "@/components/Notification";
import { ErrorState, LoadingRows } from "@/components/States";
import { useToast } from "@/components/Toast";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { useAuth } from "@/components/Auth";

// DESIGN.md pattern l "Settings" (requirements section 5, DR-17): one form, one "Save settings".
const ZONES = [
  ["America/New_York", "Eastern"], ["America/Chicago", "Central"], ["America/Denver", "Mountain"],
  ["America/Phoenix", "Arizona"], ["America/Los_Angeles", "Pacific"], ["America/Anchorage", "Alaska"], ["Pacific/Honolulu", "Hawaii"],
] as const;

export function SettingsPage() {
  const data = useLoad((a) => a.getSettings(), []);
  const heading = <h2 className="mb-lg text-heading-md">Settings</h2>;
  if (data.state === "loading") return <>{heading}<LoadingRows rows={4} label="Loading settings" /></>;
  if (data.state === "error")
    return <>{heading}<ErrorState title="We couldn't load the settings." action={<Button onClick={data.reload}>Try again</Button>} /></>;
  return <>{heading}<SettingsForm initial={data.data} /></>;
}

function SettingsForm({ initial }: { initial: OrgSettings }) {
  const api = useApi();
  const toast = useToast();
  const { auth, signedIn } = useAuth();
  const id = useId();
  const [v, setV] = useState(initial);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [server, setServer] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);
  useEffect(() => setV(initial), [initial]);

  const set = (patch: Partial<OrgSettings>) => setV((x) => ({ ...x, ...patch }));
  const field = (key: string, label: string, value: string, onChange: (s: string) => void, opts: { type?: string; help?: string } = {}) => (
    <div className="grid gap-xs">
      <Label htmlFor={`${id}-${key}`}>{label}</Label>
      <Input id={`${id}-${key}`} type={opts.type ?? "text"} value={value} autoComplete="off" aria-invalid={!!errors[key] || undefined}
        aria-describedby={[opts.help && `${id}-${key}-help`, errors[key] && `${id}-${key}-err`].filter(Boolean).join(" ") || undefined}
        onChange={(e) => onChange(e.target.value)} />
      {opts.help && <p id={`${id}-${key}-help`} className="text-body-sm text-ink-muted">{opts.help}</p>}
      {errors[key] && <p id={`${id}-${key}-err`} className="text-body-sm text-danger-fg">{errors[key]}</p>}
    </div>
  );

  return (
    <form
      noValidate
      className="grid max-w-[680px] gap-lg"
      onSubmit={async (ev) => {
        ev.preventDefault();
        if (busy) return;
        const e: Record<string, string> = {};
        if (!v.organizationName.trim()) e.org = "Enter the organization's name.";
        if (!v.emailSenderName.trim()) e.sender = "Enter a sender name.";
        if (v.escalationContact.email.trim() && !/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(v.escalationContact.email.trim()))
          e.escEmail = "Enter an email address like name@example.org.";
        setErrors(e);
        setServer([]);
        if (Object.keys(e).length) {
          document.getElementById(`${id}-${Object.keys(e)[0]}`)?.focus();
          return;
        }
        setBusy(true);
        try {
          const saved = await api.saveSettings({
            ...v,
            organizationName: v.organizationName.trim(),
            emailSenderName: v.emailSenderName.trim(),
            escalationContact: { name: v.escalationContact.name.trim(), email: v.escalationContact.email.trim() },
          });
          setV(saved);
          // DR-17: the signed-in organization now has this name and zone; every time on the page follows it.
          if (auth.state === "signedIn" && auth.user.organization)
            signedIn({ ...auth.user, organization: { ...auth.user.organization, name: saved.organizationName, timeZone: saved.timeZone } });
          toast({ tone: "success", title: "Settings saved." });
        } catch (x) {
          setServer(x instanceof ApiError ? x.problems : ["Something went wrong. Try again."]);
        } finally {
          setBusy(false);
        }
      }}
    >
      {server.length > 0 && <Notification tone="danger" title={server[0]!} role="alert" />}
      {field("org", "Organization name", v.organizationName, (s) => set({ organizationName: s }))}
      {field("sender", "Email sender name", v.emailSenderName, (s) => set({ emailSenderName: s }), { help: "Shown as the sender of document requests." })}
      <fieldset className="grid gap-lg">
        <legend className="mb-xs text-heading-sm">Escalation contact</legend>
        <p className="-mt-sm text-body-sm text-ink-muted">Escalated document requests go to this person.</p>
        {field("escName", "Name", v.escalationContact.name, (s) => set({ escalationContact: { ...v.escalationContact, name: s } }))}
        {field("escEmail", "Email", v.escalationContact.email, (s) => set({ escalationContact: { ...v.escalationContact, email: s } }), { type: "email" })}
      </fieldset>
      <div className="grid gap-xs">
        <Label htmlFor={`${id}-zone`}>Time zone</Label>
        <select id={`${id}-zone`} value={v.timeZone} aria-describedby={`${id}-zone-help`} onChange={(e) => set({ timeZone: e.target.value })}
          className="min-h-11 w-full rounded-md border border-border-control bg-canvas px-[14px] text-body">
          {!ZONES.some(([z]) => z === v.timeZone) && <option value={v.timeZone}>{v.timeZone}</option>}
          {ZONES.map(([z, name]) => <option key={z} value={z}>{name} ({z})</option>)}
        </select>
        <p id={`${id}-zone-help`} className="text-body-sm text-ink-muted">Times in EnrollCheck and its emails use this zone.</p>
      </div>
      <div>
        <Button variant="primary" type="submit" aria-busy={busy}>Save settings</Button>
      </div>
    </form>
  );
}

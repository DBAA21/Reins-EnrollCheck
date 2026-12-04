import { useId, useState, type ReactNode } from "react";
import { UserPlus, Users } from "lucide-react";
import type { AdminUser, UserChange } from "@/api/types";
import { useApi, useLoad } from "@/api/context";
import { ApiError } from "@/api/http-client";
import { useAuth } from "@/components/Auth";
import { Notification } from "@/components/Notification";
import { EmptyState, ErrorState, LoadingRows } from "@/components/States";
import { StatusTag } from "@/components/StatusTag";
import { useToast } from "@/components/Toast";
import { Button } from "@/components/ui/button";
import { Dialog, DialogClose, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { RadioGroup, RadioGroupItem } from "@/components/ui/radio-group";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { formatDateTime } from "@/lib/format";
import { ROLE_LABEL, USER_DISABLED } from "@/lib/status";

// DESIGN.md pattern l "Users" (AC-03, AC-06). Changes apply at once and end in a toast.
export function UsersPage() {
  const data = useLoad((api) => api.listUsers(), []);
  const { auth } = useAuth();
  const me = auth.state === "signedIn" ? auth.user.userId : "";

  const heading = (
    <div className="mb-lg flex flex-wrap items-center justify-between gap-md">
      <h2 className="text-heading-md">Users</h2>
      {data.state === "ready" && <UserDialog mode="add" onDone={data.reload} />}
    </div>
  );
  if (data.state === "loading") return <>{heading}<LoadingRows label="Loading users" /></>;
  if (data.state === "error")
    return (
      <>
        {heading}
        <ErrorState title="We couldn't load the users." action={<Button onClick={data.reload}>Try again</Button>} />
      </>
    );
  if (data.data.length === 0)
    return (
      <>
        {heading}
        <EmptyState icon={Users} title="No users yet">Add the people who review packets.</EmptyState>
      </>
    );
  return (
    <>
      {heading}
      <Table>
        <TableHeader>
          <TableRow>
            <TableHead>Name</TableHead>
            <TableHead>Role</TableHead>
            <TableHead>Status</TableHead>
            <TableHead>Last signed in</TableHead>
            <TableHead><span className="sr-only">Actions</span></TableHead>
          </TableRow>
        </TableHeader>
        <TableBody>
          {data.data.map((u) => (
            <TableRow key={u.userId}>
              <TableCell>
                <span className="text-body-medium">{u.name}</span>
                {u.userId === me && <span className="text-body-sm text-ink-muted"> (you)</span>}
                <span className="block text-body-sm text-ink-muted">{u.email}</span>
              </TableCell>
              <TableCell>{ROLE_LABEL[u.role]}</TableCell>
              <TableCell>{u.active ? "Active" : <StatusTag status={USER_DISABLED} />}</TableCell>
              <TableCell className="text-body-sm text-ink-muted tabular-nums">
                {u.lastSignInAt ? formatDateTime(u.lastSignInAt) : "Never"}
              </TableCell>
              <TableCell className="text-right">
                <UserDialog mode="edit" user={u} self={u.userId === me} onDone={data.reload} />
              </TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </>
  );
}

type Role = AdminUser["role"];

function UserDialog(
  props: { mode: "add"; onDone: () => void } | { mode: "edit"; user: AdminUser; self: boolean; onDone: () => void },
) {
  const api = useApi();
  const toast = useToast();
  const id = useId();
  const editing = props.mode === "edit" ? props.user : null;
  const self = props.mode === "edit" && props.self;
  const [open, setOpen] = useState(false);
  const [name, setName] = useState(editing?.name ?? "");
  const [email, setEmail] = useState("");
  const [role, setRole] = useState<Role>(editing?.role ?? "STAFF");
  const [active, setActive] = useState(editing?.active ?? true);
  const [password, setPassword] = useState("");
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [server, setServer] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);

  const reset = () => {
    setName(editing?.name ?? "");
    setEmail("");
    setRole(editing?.role ?? "STAFF");
    setActive(editing?.active ?? true);
    setPassword("");
    setErrors({});
    setServer([]);
  };

  function validate() {
    const e: Record<string, string> = {};
    if (!name.trim()) e.name = "Enter a name.";
    if (!editing) {
      if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(email.trim())) e.email = "Enter an email address like name@example.org.";
      if (password.length < 12) e.password = "Use at least 12 characters.";
    }
    return e;
  }

  const field = (key: string, label: string, input: ReactNode, help?: string) => (
    <div className="grid gap-xs">
      <Label htmlFor={`${id}-${key}`}>{label}</Label>
      {input}
      {help && <p id={`${id}-${key}-help`} className="text-body-sm text-ink-muted">{help}</p>}
      {errors[key] && <p id={`${id}-${key}-err`} className="text-body-sm text-danger-fg">{errors[key]}</p>}
    </div>
  );
  const described = (key: string, help?: boolean) =>
    [help && `${id}-${key}-help`, errors[key] && `${id}-${key}-err`].filter(Boolean).join(" ") || undefined;

  return (
    <Dialog
      open={open}
      onOpenChange={(o) => {
        setOpen(o);
        if (!o) reset();
      }}
    >
      {editing ? (
        <Button variant="ghost" type="button" onClick={() => setOpen(true)} aria-label={`Edit ${editing.name}`}>
          Edit
        </Button>
      ) : (
        <Button variant="primary" type="button" onClick={() => setOpen(true)}>
          <UserPlus aria-hidden="true" /> Add user
        </Button>
      )}
      <DialogContent onInteractOutside={(e) => e.preventDefault()}>
        <DialogHeader>
          <DialogTitle>{editing ? `Edit ${editing.name}` : "Add a user"}</DialogTitle>
          <DialogDescription>
            {editing ? editing.email : "They sign in with this email and the initial password you set."}
          </DialogDescription>
        </DialogHeader>
        <form
          noValidate
          className="grid gap-lg"
          onSubmit={async (ev) => {
            ev.preventDefault();
            if (busy) return;
            const e = validate();
            setErrors(e);
            setServer([]);
            if (Object.keys(e).length) {
              document.getElementById(`${id}-${Object.keys(e)[0]}`)?.focus();
              return;
            }
            setBusy(true);
            try {
              if (editing) {
                const change: UserChange = { name: name.trim(), role, active };
                await api.updateUser(editing.userId, change);
                toast({ tone: "success", title: `Saved changes to ${name.trim()}.` });
              } else {
                await api.createUser({ name: name.trim(), email: email.trim(), role, password });
                toast({ tone: "success", title: `Added ${name.trim()}. They can sign in now.` });
              }
              setOpen(false);
              reset();
              props.onDone();
            } catch (err) {
              setServer(err instanceof ApiError ? err.problems : ["Something went wrong. Try again."]);
            } finally {
              setBusy(false);
            }
          }}
        >
          {server.length > 0 && (
            <Notification tone="danger" title={server[0]!} role="alert">
              {server.length > 1 && (
                <ul className="list-disc pl-lg">
                  {server.slice(1).map((m) => <li key={m}>{m}</li>)}
                </ul>
              )}
            </Notification>
          )}
          {field("name", "Name", (
            <Input id={`${id}-name`} value={name} autoComplete="off" aria-invalid={!!errors.name || undefined}
              aria-describedby={described("name")} onChange={(e) => setName(e.target.value)} />
          ))}
          {!editing && field("email", "Email", (
            <Input id={`${id}-email`} type="email" value={email} autoComplete="off" aria-invalid={!!errors.email || undefined}
              aria-describedby={described("email")} onChange={(e) => setEmail(e.target.value)} />
          ))}
          {!self && (
            <fieldset className="grid gap-xs">
              <legend className="mb-xs text-body-medium">Role</legend>
              <RadioGroup value={role} onValueChange={(v) => setRole(v as Role)} className="grid gap-xxs">
                {(["STAFF", "ORG_ADMIN"] as const).map((r) => (
                  <label key={r} htmlFor={`${id}-role-${r}`} className="flex min-h-11 cursor-pointer items-center gap-sm">
                    <RadioGroupItem value={r} id={`${id}-role-${r}`} />
                    {ROLE_LABEL[r]}
                  </label>
                ))}
              </RadioGroup>
            </fieldset>
          )}
          {editing && !self && (
            <fieldset className="grid gap-xs">
              <legend className="mb-xs text-body-medium">Status</legend>
              <RadioGroup value={active ? "active" : "disabled"} onValueChange={(v) => setActive(v === "active")} className="grid gap-xxs"
                aria-describedby={`${id}-status-help`}>
                {[["active", "Active"], ["disabled", "Disabled"]].map(([v, l]) => (
                  <label key={v} htmlFor={`${id}-status-${v}`} className="flex min-h-11 cursor-pointer items-center gap-sm">
                    <RadioGroupItem value={v!} id={`${id}-status-${v}`} />
                    {l}
                  </label>
                ))}
              </RadioGroup>
              <p id={`${id}-status-help`} className="text-body-sm text-ink-muted">
                A disabled user can't sign in. Their past decisions stay in the audit log.
              </p>
            </fieldset>
          )}
          {self && <p className="text-body-sm text-ink-muted">You can't disable or demote your own account.</p>}
          {!editing && field("password", "Initial password", (
            <Input id={`${id}-password`} type="password" value={password} autoComplete="new-password"
              aria-invalid={!!errors.password || undefined} aria-describedby={described("password", true)}
              onChange={(e) => setPassword(e.target.value)} />
          ), "At least 12 characters. Share it with them in person. EnrollCheck doesn't email anyone yet.")}
          <DialogFooter>
            <DialogClose asChild>
              <Button variant="ghost" type="button">Cancel</Button>
            </DialogClose>
            <Button variant="primary" type="submit" aria-busy={busy}>
              {editing ? "Save changes" : "Add user"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}

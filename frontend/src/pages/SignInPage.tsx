import { useRef, useState } from "react";
import { useApi } from "@/api/context";
import { ApiError } from "@/api/http-client";
import { PageHeader } from "@/components/AppShell";
import { useAuth } from "@/components/Auth";
import { Notification } from "@/components/Notification";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";

// DESIGN.md Iteration Guide "Sign in" (UI-13, AC-01, AC-05).
export function SignInPage() {
  const api = useApi();
  const { auth, signedIn } = useAuth();
  const expired = auth.state === "signedOut" && auth.expired;
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const errorRef = useRef<HTMLDivElement>(null);

  return (
    <div className="max-w-[400px]">
      <PageHeader title="Sign in" />
      <form
        noValidate
        className="grid gap-lg"
        onSubmit={async (ev) => {
          ev.preventDefault();
          if (busy) return;
          if (!email.trim() || !password) {
            setError("Enter your email and password.");
            requestAnimationFrame(() => errorRef.current?.focus());
            return;
          }
          setBusy(true);
          try {
            signedIn(await api.signIn(email.trim(), password));
          } catch (e) {
            setError(e instanceof ApiError ? e.message : "Signing in didn't work. Try again.");
            setPassword("");
            requestAnimationFrame(() => errorRef.current?.focus());
          } finally {
            setBusy(false);
          }
        }}
      >
        {expired && !error && (
          <Notification tone="info" title="You were signed out after a period of inactivity." role="status">
            Sign in again to continue.
          </Notification>
        )}
        {error && (
          <div ref={errorRef} tabIndex={-1} className="outline-none">
            <Notification tone="danger" title={error} role="alert" />
          </div>
        )}
        <div className="grid gap-xs">
          <Label htmlFor="sign-in-email">Email</Label>
          <Input id="sign-in-email" type="email" autoComplete="username" value={email} onChange={(e) => setEmail(e.target.value)} />
        </div>
        <div className="grid gap-xs">
          <Label htmlFor="sign-in-password">Password</Label>
          <Input
            id="sign-in-password"
            type="password"
            autoComplete="current-password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
          />
        </div>
        <div>
          <Button variant="primary" type="submit" aria-busy={busy}>
            Sign in
          </Button>
        </div>
      </form>
    </div>
  );
}

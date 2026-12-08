import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from "react";
import type { CurrentUser, Role } from "@/api/types";
import { useApi } from "@/api/context";
import { ApiError } from "@/api/http-client";
import { setDisplayZone } from "@/lib/format";

// UI-13: signed-out people see only the sign-in page. AppShell reads this state; any request that finds the
// session gone (401) signs the page out, and signing in again keeps the URL, so the asked-for page opens.
export type Auth =
  | { state: "loading" }
  /** `expired`: the session ended on its own (AC-05), not by "Sign out". */
  | { state: "signedOut"; expired: boolean }
  | { state: "unreachable"; retry: () => void }
  | { state: "signedIn"; user: CurrentUser; signOut: () => Promise<void> };

const AuthContext = createContext<{ auth: Auth; signedIn: (u: CurrentUser) => void } | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const api = useApi();
  const [user, setUser] = useState<CurrentUser | null | "loading" | "unreachable">("loading");
  const [tick, setTick] = useState(0);
  const [expired, setExpired] = useState(false);

  useEffect(() => {
    let live = true;
    setUser("loading");
    api.currentUser().then(
      (u) => live && setUser(u),
      (e) => live && setUser(e instanceof ApiError && e.status === 401 ? null : "unreachable"),
    );
    return () => {
      live = false;
    };
  }, [api, tick]);

  useEffect(
    () =>
      api.onSignedOut(() =>
        setUser((u) => {
          if (u && typeof u === "object") setExpired(true);
          return null;
        }),
      ),
    [api],
  );

  const signOut = useCallback(async () => {
    await api.signOut().catch(() => {});
    setExpired(false);
    setUser(null);
  }, [api]);

  // DR-17: every time on the page is shown in the signed-in user's organization zone. Set here, during this render, so
  // the pages below (rendered after it) already use it; the same value on every render.
  setDisplayZone(user && typeof user === "object" ? user.organization?.timeZone : undefined);

  const auth: Auth =
    user === "loading" ? { state: "loading" }
    : user === "unreachable" ? { state: "unreachable", retry: () => setTick((t) => t + 1) }
    : user === null ? { state: "signedOut", expired }
    : { state: "signedIn", user, signOut };

  const signedIn = useCallback((u: CurrentUser) => {
    setExpired(false);
    setUser(u);
  }, []);

  return <AuthContext.Provider value={{ auth, signedIn }}>{children}</AuthContext.Provider>;
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error("useAuth outside AuthProvider");
  return ctx;
}

/** The roles that use packets, approvals and audit logs. Platform admins can't read organization data (TI-07). */
export const ORG_ROLES: Role[] = ["STAFF", "ORG_ADMIN"];

/** The signed-in role, or null while loading or signed out. */
export function useRole(): Role | null {
  const { auth } = useAuth();
  return auth.state === "signedIn" ? auth.user.role : null;
}

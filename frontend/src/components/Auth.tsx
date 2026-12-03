import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from "react";
import type { CurrentUser } from "@/api/types";
import { useApi } from "@/api/context";
import { ApiError } from "@/api/http-client";

// UI-13: signed-out people see only the sign-in page. AppShell reads this state; any request that finds the
// session gone (401) signs the page out, and signing in again keeps the URL, so the asked-for page opens.
export type Auth =
  | { state: "loading" }
  | { state: "signedOut" }
  | { state: "unreachable"; retry: () => void }
  | { state: "signedIn"; user: CurrentUser; signOut: () => Promise<void> };

const AuthContext = createContext<{ auth: Auth; signedIn: (u: CurrentUser) => void } | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const api = useApi();
  const [user, setUser] = useState<CurrentUser | null | "loading" | "unreachable">("loading");
  const [tick, setTick] = useState(0);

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

  useEffect(() => api.onSignedOut(() => setUser(null)), [api]);

  const signOut = useCallback(async () => {
    await api.signOut().catch(() => {});
    setUser(null);
  }, [api]);

  const auth: Auth =
    user === "loading" ? { state: "loading" }
    : user === "unreachable" ? { state: "unreachable", retry: () => setTick((t) => t + 1) }
    : user === null ? { state: "signedOut" }
    : { state: "signedIn", user, signOut };

  return <AuthContext.Provider value={{ auth, signedIn: setUser }}>{children}</AuthContext.Provider>;
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error("useAuth outside AuthProvider");
  return ctx;
}

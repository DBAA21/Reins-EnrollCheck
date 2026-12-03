import { createContext, useContext, useEffect, useState, type ReactNode } from "react";
import { Menu } from "lucide-react";
import { NavLink, Outlet, useLocation } from "react-router";
import type { Plugin } from "@/api/types";
import { useApi } from "@/api/context";
import { useAuth } from "@/components/Auth";
import { PluginBadge } from "@/components/PluginBadge";
import { ErrorState, LoadingRows } from "@/components/States";
import { Button } from "@/components/ui/button";
import { cn } from "@/lib/utils";
import { SignInPage } from "@/pages/SignInPage";

// DESIGN.md app-header: 60px, "EnrollCheck" as plain text, nav, plugin badge (always visible), user.
const ActivePlugin = createContext<(p: Plugin | null) => void>(() => {});
/** Pages call this with the plugin they show; the badge in the header follows (DESIGN.md pattern f). */
export function useActivePlugin(plugin: Plugin | null | undefined) {
  const set = useContext(ActivePlugin);
  useEffect(() => {
    set(plugin ?? null);
    return () => set(null);
  }, [plugin, set]);
}

const NAV = [
  { to: "/", label: "Packets", end: true },
  { to: "/new", label: "New packet", end: false },
  { to: "/approvals", label: "Approvals", end: false },
];

export function AppShell() {
  const [plugin, setPlugin] = useState<Plugin | null>(null);
  const [menuOpen, setMenuOpen] = useState(false);
  const api = useApi();
  const { auth } = useAuth();
  const signedIn = auth.state === "signedIn";
  const location = useLocation();
  useEffect(() => setMenuOpen(false), [location.pathname]);

  return (
    <ActivePlugin.Provider value={setPlugin}>
      <a
        href="#main"
        className="absolute top-[-100px] left-md z-[70] rounded-md bg-primary px-lg py-sm text-button text-on-primary no-underline focus:top-xs"
      >
        Skip to main content
      </a>
      <header className="sticky top-0 z-30 border-b border-hairline bg-canvas">
        <div className="mx-auto flex min-h-15 max-w-[1280px] flex-wrap items-center gap-x-xl gap-y-xs px-xl lg:px-xxl">
          <span className="text-heading-sm">EnrollCheck</span>
          {signedIn && <Button
            variant="ghost"
            size="icon"
            className="lg:hidden"
            aria-expanded={menuOpen}
            aria-controls="main-nav"
            aria-label="Menu"
            onClick={() => setMenuOpen((o) => !o)}
          >
            <Menu aria-hidden="true" />
          </Button>}
          {signedIn && <nav id="main-nav" aria-label="Main" className={cn("order-last w-full lg:order-none lg:w-auto", !menuOpen && "hidden lg:block")}>
            <ul className="flex flex-col lg:flex-row lg:gap-xs">
              {NAV.map((n) => (
                <li key={n.to}>
                  <NavLink
                    to={n.to}
                    end={n.end}
                    className={({ isActive }) =>
                      cn(
                        "flex min-h-11 items-center border-b-2 px-sm text-body-medium no-underline lg:min-h-15",
                        isActive ? "border-ink text-ink" : "border-transparent text-ink-muted hover:text-ink",
                      )
                    }
                  >
                    {n.label}
                  </NavLink>
                </li>
              ))}
            </ul>
          </nav>}
          <div className="ml-auto flex items-center gap-md">
            <PluginBadge plugin={plugin} fallback="All checklists" />
            {auth.state === "signedIn" && (
              <>
                <span className="text-body-sm text-ink-muted">{auth.user.name}</span>
                <Button variant="ghost" type="button" onClick={() => void auth.signOut()}>
                  Sign out
                </Button>
              </>
            )}
          </div>
        </div>
      </header>
      {api.demo && (
        <div className="border-b border-hairline bg-info-bg">
          <p className="mx-auto max-w-[1280px] px-xl py-xs text-body-sm text-info-fg lg:px-xxl">
            Demo data: every person, document and email here is made up.
          </p>
        </div>
      )}
      <main id="main" tabIndex={-1} className="mx-auto max-w-[1280px] px-xl pb-section-sm outline-none lg:px-xxl">
        {auth.state === "signedIn" ? (
          <Outlet />
        ) : auth.state === "signedOut" ? (
          <SignInPage />
        ) : auth.state === "unreachable" ? (
          <ErrorState title="We couldn't reach EnrollCheck." action={<Button onClick={auth.retry}>Try again</Button>}>
            Check that it is running, then try again.
          </ErrorState>
        ) : (
          <div className="pt-xxl"><LoadingRows rows={2} label="Loading" /></div>
        )}
      </main>
    </ActivePlugin.Provider>
  );
}

export function PageHeader({ title, children, actions }: { title: string; children?: ReactNode; actions?: ReactNode }) {
  return (
    <div className="flex flex-wrap items-start justify-between gap-md pt-xxl pb-xl">
      <div className="grid min-w-0 gap-sm">
        <h1 className="text-heading-lg">{title}</h1>
        {children}
      </div>
      {actions && <div className="flex flex-wrap gap-sm">{actions}</div>}
    </div>
  );
}

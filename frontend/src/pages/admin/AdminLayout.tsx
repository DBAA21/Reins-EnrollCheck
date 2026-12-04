import { NavLink, Outlet } from "react-router";
import { PageHeader } from "@/components/AppShell";
import { cn } from "@/lib/utils";

// DESIGN.md pattern k and l: the Org admin area, with tab-styled links to the admin screens that exist.
const SCREENS = [
  { to: "/admin/users", label: "Users" },
  { to: "/admin/checklists", label: "Checklists" },
  { to: "/admin/knowledge", label: "Knowledge" },
  { to: "/admin/requirements", label: "Requirements" },
  { to: "/admin/settings", label: "Settings" },
  { to: "/admin/model-connection", label: "Model connection" },
];

export function AdminLayout() {
  return (
    <>
      <PageHeader title="Admin" />
      <nav aria-label="Admin" className="mb-xl border-b border-hairline">
        <ul className="flex flex-wrap">
          {SCREENS.map((s) => (
            <li key={s.to}>
              <NavLink
                to={s.to}
                className={({ isActive }) =>
                  cn(
                    "-mb-px flex min-h-12 items-center border-b-2 px-lg text-body-medium no-underline",
                    isActive ? "border-ink text-ink" : "border-transparent text-ink-muted hover:text-ink",
                  )
                }
              >
                {s.label}
              </NavLink>
            </li>
          ))}
        </ul>
      </nav>
      <Outlet />
    </>
  );
}

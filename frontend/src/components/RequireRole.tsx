import type { ReactNode } from "react";
import type { Role } from "@/api/types";
import { useRole } from "@/components/Auth";
import { NotFoundPage } from "@/pages/NotFoundPage";

/**
 * DESIGN.md pattern k: a route the role can't use looks like any unknown route (UI-15). The server refuses the
 * call too (AC-04); this only keeps the screen out of sight.
 */
export function RequireRole({ roles, children }: { roles: Role[]; children: ReactNode }) {
  const role = useRole();
  return role && roles.includes(role) ? <>{children}</> : <NotFoundPage />;
}

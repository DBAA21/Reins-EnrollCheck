import { Building2 } from "lucide-react";
import { PageHeader } from "@/components/AppShell";
import { EmptyState } from "@/components/States";

// DESIGN.md pattern k: the platform admin's home. The list and "Create organization" come with frontend slice F3,
// once GET/POST /api/platform/organizations exist; until then the page says so plainly.
export function OrganizationsPage() {
  return (
    <>
      <PageHeader title="Organizations" />
      <EmptyState icon={Building2} title="Organizations can't be managed here yet">
        Creating organizations and their first Org admin comes in a later release.
      </EmptyState>
    </>
  );
}

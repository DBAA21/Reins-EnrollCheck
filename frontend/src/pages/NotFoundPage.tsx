import { SearchX } from "lucide-react";
import { Link } from "react-router";
import { useRole } from "@/components/Auth";
import { EmptyState } from "@/components/States";

export function NotFoundPage() {
  const platform = useRole() === "PLATFORM_ADMIN";
  return (
    <EmptyState
      icon={SearchX}
      title="This page doesn't exist"
      page
      action={<Link to="/">{platform ? "Back to organizations" : "Back to packets"}</Link>}
    >
      {platform ? "Check the link, or go back to the organization list." : "Check the link, or go back to the packet list."}
    </EmptyState>
  );
}

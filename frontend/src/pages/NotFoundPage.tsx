import { SearchX } from "lucide-react";
import { Link } from "react-router";
import { EmptyState } from "@/components/States";

export function NotFoundPage() {
  return (
    <EmptyState icon={SearchX} title="This page doesn't exist" page action={<Link to="/">Back to packets</Link>}>
      Check the link, or go back to the packet list.
    </EmptyState>
  );
}

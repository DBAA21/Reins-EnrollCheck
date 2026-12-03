import { Puzzle } from "lucide-react";
import type { Plugin } from "@/api/types";

// DESIGN.md plugin-badge: the same neutral style for every plugin; shortens below 1024px.
export function PluginBadge({ plugin, fallback }: { plugin?: Plugin | null; fallback?: string }) {
  const full = plugin?.displayName ?? fallback ?? "No checklist selected";
  const short = plugin?.shortName ?? full;
  return (
    <span className="inline-flex items-center gap-xs rounded-sm bg-surface px-[10px] py-xxs text-body-sm-medium text-ink">
      <Puzzle className="size-4" aria-hidden="true" />
      <span className="sr-only">Checklist: </span>
      <span className="hidden lg:inline">{full}</span>
      <span className="lg:hidden">{short}</span>
    </span>
  );
}

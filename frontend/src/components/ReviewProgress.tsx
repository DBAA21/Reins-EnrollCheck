import { useEffect, useState } from "react";
import { Check, Circle, Loader } from "lucide-react";
import type { ReviewPhase } from "@/api/types";
import { useMediaQuery } from "@/hooks/useMediaQuery";
import { cn } from "@/lib/utils";

// DESIGN.md "Loading": a running review shows plain-language steps with the current one marked, plus the
// elapsed time (UI-04). Step changes are announced politely. Under reduced motion the spinner is static.
const STEPS: { phase: ReviewPhase; label: string }[] = [
  { phase: "READING", label: "Reading documents" },
  { phase: "LOOKING_UP", label: "Looking up the rules" },
  { phase: "CHECKING", label: "Checking requirements" },
  { phase: "DOUBLE_CHECKING", label: "Double-checking issues" },
  { phase: "PREPARING", label: "Preparing document requests" },
];

export function ReviewProgress({ phase, startedAt }: { phase: ReviewPhase; startedAt?: string }) {
  const reduced = useMediaQuery("(prefers-reduced-motion: reduce)");
  const [now, setNow] = useState(Date.now());
  useEffect(() => {
    const t = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(t);
  }, []);
  const current = phase === "DONE" ? STEPS.length : STEPS.findIndex((s) => s.phase === phase);
  const elapsed = startedAt ? Math.max(0, Math.round((now - Date.parse(startedAt)) / 1000)) : 0;
  const label = current < STEPS.length ? STEPS[current]!.label : "Review finished";

  return (
    <section aria-labelledby="progress-title" className="grid gap-md rounded-lg border border-hairline p-xl">
      <h2 id="progress-title" className="text-heading-md">
        Reviewing the packet
      </h2>
      <p aria-live="polite" className="text-body-medium">
        {reduced && current < STEPS.length ? "Working… " : ""}
        {label}
      </p>
      <ol className="grid gap-xs">
        {STEPS.map((s, i) => {
          const done = i < current;
          const active = i === current;
          return (
            <li key={s.phase} className={cn("flex items-center gap-sm", !done && !active && "text-ink-muted")} aria-current={active ? "step" : undefined}>
              {done ? (
                <Check className="size-5 text-success-fg" aria-hidden="true" />
              ) : active ? (
                <Loader className={cn("size-5", !reduced && "animate-spin")} aria-hidden="true" />
              ) : (
                <Circle className="size-5" aria-hidden="true" />
              )}
              <span>
                {s.label}
                <span className="sr-only">{done ? " (done)" : active ? " (in progress)" : " (not started)"}</span>
              </span>
            </li>
          );
        })}
      </ol>
      <p className="text-body-sm text-ink-muted tabular-nums">
        Elapsed: {Math.floor(elapsed / 60)} min {elapsed % 60} s
      </p>
    </section>
  );
}

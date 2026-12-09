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

/** How long a quick review keeps its finished steps on screen before the results open. */
export const HOLD_MS = 1500;
/** A review that took at least this long opens its results right away: no added wait on a slow review. */
export const QUICK_MS = 5000;

/**
 * UI-04: milliseconds to wait before opening the results, so a review that finished in a blink still shows its
 * steps checked for a moment. Zero for a slow review and for one that stopped (its error is on the next page).
 */
export function resultsDelay(startedAtMs: number, finishedAtMs: number, phase: ReviewPhase) {
  if (phase === "FAILED") return 0;
  return finishedAtMs - startedAtMs < QUICK_MS ? HOLD_MS : 0;
}

/**
 * `finished`: the review has reached `phase` and nothing more runs before the results open, so every step up to
 * and including it is checked (PREPARING then means its document requests are waiting for approval).
 */
export function ReviewProgress({ phase, startedAt, finished = false }: { phase: ReviewPhase; startedAt?: string; finished?: boolean }) {
  const reduced = useMediaQuery("(prefers-reduced-motion: reduce)");
  const [now, setNow] = useState(Date.now());
  useEffect(() => {
    const t = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(t);
  }, []);
  const at = STEPS.findIndex((s) => s.phase === phase);
  const current = phase === "DONE" ? STEPS.length : finished && at >= 0 ? at + 1 : at;
  const elapsed = startedAt ? Math.max(0, Math.round((now - Date.parse(startedAt)) / 1000)) : 0;
  const complete = current >= STEPS.length;
  const waiting = complete && phase === "PREPARING";
  const label =
    !complete ? STEPS[current]!.label
    : waiting ? "Review finished. Its document requests are waiting for approval."
    : "Review finished";

  // Demo polish round 2: once every step is done, the heading says so instead of "Reviewing the packet". The live
  // line keeps announcing the change; it is visually hidden then, so the heading isn't repeated on screen.
  return (
    <section aria-labelledby="progress-title" className="grid gap-md rounded-lg border border-hairline p-xl">
      <h2 id="progress-title" className="text-heading-md">
        {complete ? "Review finished" : "Reviewing the packet"}
      </h2>
      <p aria-live="polite" className={complete ? "sr-only" : "text-body-medium"}>
        {reduced && !complete ? "Working… " : ""}
        {label}
      </p>
      {waiting && (
        <p aria-hidden="true" className="text-body-medium">
          Its document requests are waiting for approval.
        </p>
      )}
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

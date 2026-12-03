import { useEffect, useState } from "react";
import { Eye, EyeOff } from "lucide-react";
import type { SensitiveKind } from "@/api/types";
import { Button } from "@/components/ui/button";

// DESIGN.md pattern g; FR-29 (re-mask after 60 s or on leaving the view), FR-30 (log each reveal).
export const REMASK_MS = 60_000;

const NAME: Record<SensitiveKind, string> = { ssn: "SSN", dob: "date of birth", health: "health details" };
const SPOKEN: Record<SensitiveKind, string> = {
  ssn: "Social Security number, hidden",
  dob: "Date of birth, hidden",
  health: "Health details, hidden",
};

export function masked(kind: SensitiveKind, value: string, showLastFour = false) {
  switch (kind) {
    case "ssn":
      return showLastFour ? `•••-••-${value.slice(-4)}` : "•••-••-••••";
    case "dob":
      return "••/••/••••";
    case "health":
      return "Health details hidden";
  }
}

export function MaskedValue({
  kind,
  value,
  showLastFour = false,
  onReveal,
}: {
  kind: SensitiveKind;
  value: string;
  showLastFour?: boolean;
  onReveal?: (kind: SensitiveKind, label: string) => void;
}) {
  const [revealed, setRevealed] = useState(false);

  useEffect(() => {
    if (!revealed) return;
    const timer = setTimeout(() => setRevealed(false), REMASK_MS);
    const onHide = () => document.visibilityState === "hidden" && setRevealed(false);
    document.addEventListener("visibilitychange", onHide);
    return () => {
      clearTimeout(timer);
      document.removeEventListener("visibilitychange", onHide);
    };
  }, [revealed]);
  // Leaving the view unmounts this component, which drops the revealed state (FR-29).

  const name = NAME[kind];
  return (
    <span className="inline-flex flex-wrap items-center gap-xs">
      {revealed ? (
        <span className="font-mono text-code">{value}</span>
      ) : (
        <>
          <span aria-hidden="true" className="text-ink-muted">{masked(kind, value, showLastFour)}</span>
          <span className="sr-only">{SPOKEN[kind]}</span>
        </>
      )}
      <Button
        variant="ghost"
        type="button"
        aria-pressed={revealed}
        onClick={() => {
          if (!revealed) onReveal?.(kind, name);
          setRevealed((r) => !r);
        }}
      >
        {revealed ? <EyeOff aria-hidden="true" /> : <Eye aria-hidden="true" />}
        {revealed ? `Hide ${name}` : `Show ${name}`}
      </Button>
    </span>
  );
}

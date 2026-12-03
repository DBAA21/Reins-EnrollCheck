import { cn } from "@/lib/utils";
import type { StatusInfo, Tone } from "@/lib/status";

// DESIGN.md status-tag-*: 16px icon + text label + tone. The label is the accessible name; color is never alone.
export const TONE_TAG: Record<Tone, string> = {
  danger: "bg-danger-bg text-danger-fg",
  attention: "bg-attention-bg text-attention-fg",
  success: "bg-success-bg text-success-fg",
  neutral: "bg-neutral-bg text-neutral-fg",
  warning: "bg-warning-bg text-warning-fg",
};

export const TONE_TEXT: Record<Tone, string> = {
  danger: "text-danger-fg",
  attention: "text-attention-fg",
  success: "text-success-fg",
  neutral: "text-neutral-fg",
  warning: "text-warning-fg",
};

export function StatusTag({ status, className }: { status: StatusInfo; className?: string }) {
  const Icon = status.icon;
  return (
    <span
      className={cn(
        "inline-flex min-h-7 shrink-0 items-center gap-[6px] rounded-sm px-[10px] py-[3px] text-body-sm-medium whitespace-nowrap",
        TONE_TAG[status.tone],
        className,
      )}
    >
      <Icon className="size-4" aria-hidden="true" />
      <span>{status.label}</span>
    </span>
  );
}

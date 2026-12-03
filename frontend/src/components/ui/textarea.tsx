import * as React from "react";
import { cn } from "@/lib/utils";

// DESIGN.md textarea.
function Textarea({ className, ...props }: React.ComponentProps<"textarea">) {
  return (
    <textarea
      data-slot="textarea"
      className={cn(
        "min-h-28 w-full rounded-md border border-border-control bg-canvas px-[14px] py-[10px] text-body text-ink placeholder:text-ink-muted",
        "aria-invalid:border-2 aria-invalid:border-danger-fg disabled:cursor-not-allowed disabled:bg-surface disabled:text-ink-muted",
        className,
      )}
      {...props}
    />
  );
}

export { Textarea };

import * as React from "react";
import { cn } from "@/lib/utils";

// DESIGN.md text-input / text-input-error / text-input-disabled.
function Input({ className, type, ...props }: React.ComponentProps<"input">) {
  return (
    <input
      type={type}
      data-slot="input"
      className={cn(
        "min-h-11 w-full min-w-0 rounded-md border border-border-control bg-canvas px-[14px] py-[10px] text-body text-ink placeholder:text-ink-muted pointer-coarse:min-h-12",
        "aria-invalid:border-2 aria-invalid:border-danger-fg disabled:cursor-not-allowed disabled:bg-surface disabled:text-ink-muted",
        className,
      )}
      {...props}
    />
  );
}

export { Input };

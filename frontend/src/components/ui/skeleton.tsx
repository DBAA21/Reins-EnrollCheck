import * as React from "react";
import { cn } from "@/lib/utils";

// DESIGN.md skeleton: surface-hover blocks at real row heights. No shimmer animation.
function Skeleton({ className, ...props }: React.ComponentProps<"div">) {
  return <div data-slot="skeleton" aria-hidden="true" className={cn("rounded-xs bg-surface-hover", className)} {...props} />;
}

export { Skeleton };

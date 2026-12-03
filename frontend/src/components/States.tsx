import type { ReactNode } from "react";
import { CircleAlert, type LucideIcon } from "lucide-react";
import { Skeleton } from "@/components/ui/skeleton";
import { cn } from "@/lib/utils";

// DESIGN.md "Empty, loading and error states".
export function EmptyState({
  icon: Icon,
  title,
  children,
  action,
  page = false,
}: {
  icon: LucideIcon;
  title: string;
  children?: ReactNode;
  action?: ReactNode;
  page?: boolean;
}) {
  const H = page ? "h1" : "h2";
  return (
    <div className="grid justify-items-center gap-sm px-xl py-section-sm text-center">
      <Icon className="size-10 text-ink-muted" aria-hidden="true" />
      <H className={page ? "text-heading-lg" : "text-heading-md"}>{title}</H>
      {children && <p className="max-w-[680px]">{children}</p>}
      {action}
    </div>
  );
}

export function LoadingRows({ rows = 4, label = "Loading" }: { rows?: number; label?: string }) {
  return (
    <div role="status" aria-live="polite" className="grid gap-xs">
      <span className="sr-only">{label}…</span>
      {Array.from({ length: rows }, (_, i) => (
        <Skeleton key={i} className="h-14 w-full" />
      ))}
    </div>
  );
}

export function ErrorState({
  title,
  children,
  action,
  details,
  className,
}: {
  title: string;
  children?: ReactNode;
  action?: ReactNode;
  details?: string;
  className?: string;
}) {
  return (
    <div role="alert" className={cn("grid justify-items-center gap-sm px-xl py-section-sm text-center", className)}>
      <CircleAlert className="size-10 text-danger-fg" aria-hidden="true" />
      <h2 className="text-heading-md">{title}</h2>
      {children && <div className="max-w-[680px]">{children}</div>}
      {action}
      {details && (
        <details className="w-full max-w-[680px] text-left">
          <summary className="inline-flex min-h-11 cursor-pointer items-center rounded-sm px-sm text-button hover:bg-surface-hover">
            Technical details
          </summary>
          <pre className="mt-xs overflow-auto rounded-md bg-surface px-md py-sm font-mono text-code whitespace-pre-wrap">{details}</pre>
        </details>
      )}
    </div>
  );
}

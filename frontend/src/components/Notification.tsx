import type { ReactNode } from "react";
import { CircleAlert, CircleCheck, Info, TriangleAlert, type LucideIcon } from "lucide-react";
import { cn } from "@/lib/utils";

// DESIGN.md notification-info / -caution / -success / -danger: tone background, tone icon and title, ink body.
export type NoticeTone = "info" | "caution" | "success" | "danger";

const STYLE: Record<NoticeTone, { box: string; accent: string; icon: LucideIcon }> = {
  info: { box: "bg-info-bg", accent: "text-info-fg", icon: Info },
  caution: { box: "bg-caution-bg", accent: "text-caution-fg", icon: TriangleAlert },
  success: { box: "bg-success-bg", accent: "text-success-fg", icon: CircleCheck },
  danger: { box: "bg-danger-bg", accent: "text-danger-fg", icon: CircleAlert },
};

export function Notification({
  tone,
  title,
  children,
  action,
  className,
  role,
}: {
  tone: NoticeTone;
  title: string;
  children?: ReactNode;
  action?: ReactNode;
  className?: string;
  role?: "status" | "alert";
}) {
  const s = STYLE[tone];
  const Icon = s.icon;
  return (
    <div role={role} className={cn("flex items-start gap-sm rounded-md px-lg py-md text-body text-ink", s.box, className)}>
      <Icon className={cn("mt-[2px] size-5 shrink-0", s.accent)} aria-hidden="true" />
      <div className="grid min-w-0 flex-1 gap-xxs">
        <p className={cn("text-body-medium", s.accent)}>{title}</p>
        {children && <div>{children}</div>}
      </div>
      {action && <div className="shrink-0">{action}</div>}
    </div>
  );
}

import { createContext, useCallback, useContext, useState, type ReactNode } from "react";
import { CircleAlert, CircleCheck, Info, X } from "lucide-react";
import { Toast as ToastPrimitive } from "radix-ui";
import { cn } from "@/lib/utils";

// DESIGN.md toast: top-right below the app header, 400px, Elevation 4. Success and info close after 8 s (Radix
// pauses on hover and focus); errors stay until closed.
type ToastTone = "success" | "info" | "danger";
interface ToastItem {
  id: number;
  tone: ToastTone;
  title: string;
  body?: string;
}

const ToastContext = createContext<(t: Omit<ToastItem, "id">) => void>(() => {});
export const useToast = () => useContext(ToastContext);

const ICON = { success: CircleCheck, info: Info, danger: CircleAlert };
const ACCENT = { success: "text-success-fg", info: "text-info-fg", danger: "text-danger-fg" };

export function ToastProvider({ children }: { children: ReactNode }) {
  const [items, setItems] = useState<ToastItem[]>([]);
  const push = useCallback((t: Omit<ToastItem, "id">) => setItems((list) => [...list, { ...t, id: Date.now() + list.length }]), []);
  return (
    <ToastContext.Provider value={push}>
      <ToastPrimitive.Provider swipeDirection="right" label="Notification">
        {children}
        {items.map((t) => {
          const Icon = ICON[t.tone];
          return (
            <ToastPrimitive.Root
              key={t.id}
              type={t.tone === "danger" ? "foreground" : "background"}
              duration={t.tone === "danger" ? Infinity : 8000}
              onOpenChange={(open) => !open && setItems((list) => list.filter((x) => x.id !== t.id))}
              className="flex items-start gap-sm rounded-md bg-canvas px-lg py-md text-body text-ink shadow-floating"
            >
              <Icon className={cn("mt-[2px] size-5 shrink-0", ACCENT[t.tone])} aria-hidden="true" />
              <div className="grid flex-1 gap-xxs">
                <ToastPrimitive.Title className="text-body-medium">{t.title}</ToastPrimitive.Title>
                {t.body && <ToastPrimitive.Description>{t.body}</ToastPrimitive.Description>}
              </div>
              <ToastPrimitive.Close
                aria-label="Close notification"
                className="inline-flex size-11 shrink-0 cursor-pointer items-center justify-center rounded-sm hover:bg-surface-hover"
              >
                <X className="size-5" aria-hidden="true" />
              </ToastPrimitive.Close>
            </ToastPrimitive.Root>
          );
        })}
        <ToastPrimitive.Viewport className="fixed top-[72px] right-xl z-[60] grid w-[400px] max-w-[calc(100vw-2*var(--spacing-xl))] gap-sm outline-none" />
      </ToastPrimitive.Provider>
    </ToastContext.Provider>
  );
}

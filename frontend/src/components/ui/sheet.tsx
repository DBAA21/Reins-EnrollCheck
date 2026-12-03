import * as React from "react";
import { XIcon } from "lucide-react";
import { Dialog as SheetPrimitive } from "radix-ui";
import { cn } from "@/lib/utils";

// shadcn/ui Sheet, restyled to DESIGN.md "Components → Side panel": 480px from the right, Elevation 4.
// modal=false (≥1280px) pushes content and keeps the page usable; modal=true overlays with the scrim.
const Sheet = SheetPrimitive.Root;
const SheetClose = SheetPrimitive.Close;

function SheetContent({
  className,
  children,
  modal = true,
  ...props
}: React.ComponentProps<typeof SheetPrimitive.Content> & { modal?: boolean }) {
  return (
    <SheetPrimitive.Portal>
      {modal && <SheetPrimitive.Overlay data-slot="sheet-overlay" className="fixed inset-0 z-40 bg-overlay-scrim" />}
      <SheetPrimitive.Content
        data-slot="sheet-content"
        role={modal ? "dialog" : "complementary"}
        className={cn(
          "fixed right-0 bottom-0 z-50 flex w-[480px] max-w-full flex-col gap-md overflow-y-auto border-l border-hairline bg-canvas p-xl text-body text-ink shadow-floating",
          // Non-modal (≥1280px): start below the 60px app header so the plugin badge stays visible (pattern f).
          modal ? "top-0" : "top-15",
          "transition-transform duration-200 ease-(--ease-enter) data-[state=closed]:translate-x-full",
          className,
        )}
        {...props}
      >
        {children}
      </SheetPrimitive.Content>
    </SheetPrimitive.Portal>
  );
}

function SheetHeader({ className, children, ...props }: React.ComponentProps<"div">) {
  return (
    <div data-slot="sheet-header" className={cn("flex items-start justify-between gap-xs", className)} {...props}>
      <div className="grid gap-xxs">{children}</div>
      <SheetPrimitive.Close
        className="inline-flex size-11 shrink-0 cursor-pointer items-center justify-center rounded-sm text-ink hover:bg-surface-hover"
        aria-label="Close panel"
        title="Close panel"
      >
        <XIcon className="size-5" aria-hidden="true" />
      </SheetPrimitive.Close>
    </div>
  );
}

function SheetTitle({ className, ...props }: React.ComponentProps<typeof SheetPrimitive.Title>) {
  return <SheetPrimitive.Title data-slot="sheet-title" tabIndex={-1} className={cn("text-heading-md text-ink", className)} {...props} />;
}

function SheetDescription({ className, ...props }: React.ComponentProps<typeof SheetPrimitive.Description>) {
  return <SheetPrimitive.Description data-slot="sheet-description" className={cn("text-body-sm text-ink-muted", className)} {...props} />;
}

export { Sheet, SheetClose, SheetContent, SheetHeader, SheetTitle, SheetDescription };

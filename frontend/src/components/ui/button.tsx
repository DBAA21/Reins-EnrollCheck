import * as React from "react";
import { cva, type VariantProps } from "class-variance-authority";
import { Slot } from "radix-ui";
import { cn } from "@/lib/utils";

// shadcn/ui Button, restyled to DESIGN.md "Components → Buttons": ink primary, outlined secondary, ghost,
// danger only for irreversible actions. 44px tall, 48px with a coarse pointer.
const buttonVariants = cva(
  "inline-flex shrink-0 cursor-pointer items-center justify-center gap-xs whitespace-nowrap text-button transition-colors duration-150 ease-(--ease-enter) disabled:cursor-not-allowed aria-busy:cursor-progress [&_svg]:pointer-events-none [&_svg]:shrink-0 [&_svg:not([class*='size-'])]:size-5",
  {
    variants: {
      variant: {
        primary:
          "rounded-md bg-primary px-lg text-on-primary hover:bg-primary-hover active:bg-primary-pressed disabled:bg-hairline disabled:text-ink-muted",
        secondary:
          "rounded-md border border-border-control bg-canvas px-[19px] text-ink hover:bg-surface-hover disabled:border-hairline disabled:bg-hairline disabled:text-ink-muted",
        ghost: "rounded-sm bg-transparent px-sm text-ink hover:bg-surface-hover disabled:text-ink-muted",
        danger:
          "rounded-md bg-danger-fg px-lg text-on-primary hover:opacity-90 disabled:bg-hairline disabled:text-ink-muted",
      },
      size: {
        default: "min-h-11 pointer-coarse:min-h-12",
        icon: "size-11 pointer-coarse:size-12 px-0",
      },
    },
    defaultVariants: { variant: "secondary", size: "default" },
  },
);

function Button({
  className,
  variant,
  size,
  asChild = false,
  ...props
}: React.ComponentProps<"button"> & VariantProps<typeof buttonVariants> & { asChild?: boolean }) {
  const Comp = asChild ? Slot.Root : "button";
  return (
    <Comp
      data-slot="button"
      data-variant={variant}
      className={cn(buttonVariants({ variant, size, className }))}
      {...props}
    />
  );
}

export { Button, buttonVariants };

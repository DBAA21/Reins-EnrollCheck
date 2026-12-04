import { useId, useState, type ReactNode } from "react";
import { Button } from "@/components/ui/button";
import { Dialog, DialogClose, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Label } from "@/components/ui/label";
import { Textarea } from "@/components/ui/textarea";

/**
 * A dialog that asks for a required reason before an action (DESIGN.md pattern d "Reject", pattern b "Dismiss
 * issue"): an inline error on an empty reason, and the scrim doesn't close it once something is typed.
 */
export function ReasonDialog({
  trigger,
  title,
  description,
  label,
  help,
  missing,
  action,
  onConfirm,
}: {
  /** The button that opens the dialog; it gets the open handler. */
  trigger: (open: () => void) => ReactNode;
  title: string;
  description: ReactNode;
  label: string;
  help: string;
  /** The inline error for an empty reason. */
  missing: string;
  /** The primary button's label, repeating the title's verb. */
  action: string;
  onConfirm: (reason: string) => Promise<void>;
}) {
  const [open, setOpen] = useState(false);
  const [reason, setReason] = useState("");
  const [error, setError] = useState(false);
  const [busy, setBusy] = useState(false);
  const id = useId();
  return (
    <Dialog
      open={open}
      onOpenChange={(o) => {
        setOpen(o);
        if (!o) setError(false);
      }}
    >
      {trigger(() => setOpen(true))}
      <DialogContent onInteractOutside={(e) => reason && e.preventDefault()}>
        <DialogHeader>
          <DialogTitle>{title}</DialogTitle>
          <DialogDescription>{description}</DialogDescription>
        </DialogHeader>
        <form
          className="grid gap-lg"
          noValidate
          onSubmit={async (e) => {
            e.preventDefault();
            if (busy) return;
            if (!reason.trim()) {
              setError(true);
              document.getElementById(`${id}-reason`)?.focus();
              return;
            }
            setBusy(true);
            try {
              await onConfirm(reason.trim());
              setOpen(false);
              setReason("");
            } finally {
              setBusy(false);
            }
          }}
        >
          <div className="grid gap-xs">
            <Label htmlFor={`${id}-reason`}>{label}</Label>
            <Textarea
              id={`${id}-reason`}
              value={reason}
              aria-invalid={error || undefined}
              aria-describedby={`${id}-help${error ? ` ${id}-err` : ""}`}
              onChange={(e) => {
                setReason(e.target.value);
                if (e.target.value.trim()) setError(false);
              }}
              onBlur={() => setError(!reason.trim())}
            />
            <p id={`${id}-help`} className="text-body-sm text-ink-muted">
              {help}
            </p>
            {error && (
              <p id={`${id}-err`} className="text-body-sm text-danger-fg">
                {missing}
              </p>
            )}
          </div>
          <DialogFooter>
            <DialogClose asChild>
              <Button variant="ghost" type="button">Cancel</Button>
            </DialogClose>
            <Button variant="primary" type="submit" aria-busy={busy}>
              {action}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}

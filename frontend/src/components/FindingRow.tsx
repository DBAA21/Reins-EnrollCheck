import { useState } from "react";
import { CircleX, FileText } from "lucide-react";
import { Link } from "react-router";
import type { Citation, Finding, Packet, SensitiveKind } from "@/api/types";
import { Button } from "@/components/ui/button";
import { Dialog, DialogClose, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Label } from "@/components/ui/label";
import { Textarea } from "@/components/ui/textarea";
import { MaskedValue } from "@/components/MaskedValue";
import { ReasonDialog } from "@/components/ReasonDialog";
import { StatusTag, TONE_TEXT } from "@/components/StatusTag";
import { NO_VALID_CITATION, citationSource, findingStatus, secondCheck, unsupported } from "@/lib/status";
import { documentName, ruleRef } from "@/lib/labels";
import { cn } from "@/lib/utils";

// DESIGN.md pattern b: status + what's wrong, which document, citation, evidence, second check.
export function FindingRow({
  finding: f,
  others = [],
  packet,
  onOpenCitation,
  onMarkReviewed,
  onReveal,
  onDismiss,
  showDocument = false,
}: {
  /** UI-07: offered once the review has finished (DESIGN.md pattern b). Gets every finding the row stands for. */
  onDismiss?: (findingIds: string[], reason: string) => Promise<void>;
  /** True where the group title doesn't already name the document (the "Needs a human look" group). */
  showDocument?: boolean;
  finding: Finding;
  /** Findings that say the same thing (the same missing document): the row shows them once, with all citations. */
  others?: Finding[];
  packet: Packet;
  /** `finding` is the one the citation belongs to. */
  onOpenCitation: (c: Citation, opener: HTMLElement, finding: Finding) => void;
  onMarkReviewed: (findingId: string, note: string) => Promise<void>;
  onReveal: (kind: SensitiveKind, label: string) => void;
}) {
  const isUnsupported = unsupported(f);
  const doc = packet.documents.find((d) => d.documentId === f.documentId);
  const check = secondCheck(f.status);
  const all = [f, ...others];
  // One line per cited rule (demo polish round 2): findings merged into one row, or one rule citing several passages,
  // would otherwise repeat the same "Regulation: [rule] · Rule X" line. The first passage opens in the side panel.
  const citations = all
    .flatMap((x) => x.citations.filter((c) => c.resolves).map((c) => ({ c, owner: x })))
    .filter((x, i, list) => list.findIndex((y) => citationKey(y.c) === citationKey(x.c)) === i);

  return (
    <li
      className={cn(
        "flex min-h-18 flex-wrap items-start gap-x-md gap-y-xs border-b border-hairline bg-canvas px-lg py-md last:border-b-0 hover:bg-surface-hover md:flex-nowrap",
        isUnsupported && "outline-1 -outline-offset-1 outline-border-control outline-dashed",
      )}
    >
      <div className="grid w-full min-w-0 gap-xs md:w-auto md:flex-1">
      <div className="flex flex-wrap items-center gap-x-sm gap-y-xs">
        <StatusTag status={findingStatus(f)} />
        {isUnsupported && <StatusTag status={NO_VALID_CITATION} />}
        <p className="text-body-medium">{f.summary}</p>
      </div>
      {showDocument && <p className="text-body-sm text-ink-muted">{doc ? documentName(doc) : "Not in packet"}</p>}

      <div className="grid gap-xxs text-body-sm">
        {isUnsupported ? (
          <p>No rule was found for this issue. Check it yourself before acting on it.</p>
        ) : (
          citations.map(({ c, owner }) => (
            <p key={`${owner.findingId}|${c.chunkId}`}>
              <span className="text-body-sm-medium">{citationSource(c)}: </span>
              <button
                type="button"
                className="cursor-pointer text-left text-ink underline decoration-1 underline-offset-3 hover:decoration-2"
                onClick={(e) => onOpenCitation(c, e.currentTarget, owner)}
              >
                {c.ruleName}
              </button>
              <span className="text-ink-muted"> · Rule {ruleRef(c.ruleId)} · {c.sectionLabel}</span>
            </p>
          ))
        )}
      </div>

      <Evidence finding={f} packet={packet} onReveal={onReveal} />

      {check && (
        <p className={cn("flex items-center gap-[6px] text-body-sm", TONE_TEXT[check.tone])}>
          <check.icon className="size-4" aria-hidden="true" />
          {check.label}
        </p>
      )}
      {f.status === "UNVERIFIED" && f.verdictReason && (
        <p className="max-w-[680px] text-body-sm">The second check said: {f.verdictReason}</p>
      )}

      {isUnsupported &&
        (f.reviewedBy ? (
          <p className="text-body-sm text-ink-muted">Marked as reviewed by {f.reviewedBy}.</p>
        ) : (
          <MarkReviewed findingId={f.findingId} onConfirm={onMarkReviewed} />
        ))}
      </div>

      {onDismiss && (
        <div className="-my-xxs shrink-0">
          <ReasonDialog
            trigger={(open) => (
              <Button variant="ghost" type="button" onClick={open}>
                <CircleX aria-hidden="true" /> Dismiss issue
              </Button>
            )}
            title="Dismiss this issue?"
            description={f.summary}
            label="Why is this issue wrong? (required)"
            help="Your name and reason are saved in the audit log."
            missing="Write why this issue is wrong before dismissing it."
            action="Dismiss issue"
            onConfirm={(reason) => onDismiss(all.map((x) => x.findingId), reason)}
          />
        </div>
      )}
    </li>
  );
}

/** What a citation line shows: its source, rule ID (without the check suffix) and rule name. */
const citationKey = (c: Citation) => `${citationSource(c)}|${ruleRef(c.ruleId)}|${c.ruleName}`;

function Evidence({ finding: f, packet, onReveal }: { finding: Finding; packet: Packet; onReveal: (k: SensitiveKind, l: string) => void }) {
  const doc = (id: string | null) => packet.documents.find((d) => d.documentId === id);
  const label = (id: string | null) => {
    const d = doc(id);
    return d ? documentName(d) : "the packet";
  };
  return (
    <ul className="grid gap-xxs text-body-sm">
      {f.evidence.map((e, i) => {
        if (e.packetDocuments) {
          // Names, never the internal document IDs (DESIGN.md pattern h); a document the packet doesn't list is counted.
          const found = e.packetDocuments.map(doc).filter((d) => d !== undefined).map(documentName);
          const unknown = e.packetDocuments.length - found.length;
          const names = unknown > 0 ? [...found, found.length ? `${unknown} more` : `${unknown} ${unknown === 1 ? "document" : "documents"}`] : found;
          return <li key={i} className="text-ink-muted">Looked in: {names.join(", ") || "no documents"}</li>;
        }
        const where = `${e.page ? `Page ${e.page} of ` : ""}${label(e.documentId)}`;
        return (
          <li key={i} className="flex flex-wrap items-center gap-x-xs">
            <FileText className="size-4 text-ink-muted" aria-hidden="true" />
            {e.documentId && e.page ? (
              <span>
                <Link to={`/packets/${packet.packetId}/documents/${e.documentId}?page=${e.page}&issue=${f.findingId}`}>{where}</Link>:
              </span>
            ) : (
              <span>{where}:</span>
            )}
            {e.quote ? (
              e.sensitive ? (
                <MaskedValue kind={e.sensitive} value={e.quote} onReveal={onReveal} />
              ) : (
                <q>{e.quote}</q>
              )
            ) : (
              <span>the field “{e.field}” is blank</span>
            )}
          </li>
        );
      })}
    </ul>
  );
}

function MarkReviewed({ findingId, onConfirm }: { findingId: string; onConfirm: (id: string, note: string) => Promise<void> }) {
  const [note, setNote] = useState("");
  const [busy, setBusy] = useState(false);
  const [open, setOpen] = useState(false);
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <div>
        <Button variant="secondary" type="button" onClick={() => setOpen(true)}>
          Mark as reviewed
        </Button>
      </div>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Mark this issue as reviewed?</DialogTitle>
          <DialogDescription>
            Confirm that you checked this issue yourself. Your name and note are saved in the audit log.
          </DialogDescription>
        </DialogHeader>
        <div className="grid gap-xs">
          <Label htmlFor={`note-${findingId}`}>Note (optional)</Label>
          <Textarea id={`note-${findingId}`} value={note} onChange={(e) => setNote(e.target.value)} />
        </div>
        <DialogFooter>
          <DialogClose asChild>
            <Button variant="ghost" type="button">Cancel</Button>
          </DialogClose>
          <Button
            variant="primary"
            type="button"
            aria-busy={busy}
            onClick={async () => {
              if (busy) return;
              setBusy(true);
              await onConfirm(findingId, note.trim());
              setBusy(false);
              setOpen(false);
            }}
          >
            Mark as reviewed
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}

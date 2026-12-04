import { useRef } from "react";
import type { Citation } from "@/api/types";
import { useLoad } from "@/api/context";
import { LoadingRows, ErrorState } from "@/components/States";
import { Sheet, SheetContent, SheetDescription, SheetHeader, SheetTitle } from "@/components/ui/sheet";
import { Button } from "@/components/ui/button";
import { WIDE, useMediaQuery } from "@/hooks/useMediaQuery";
import { citationSource } from "@/lib/status";

// DESIGN.md pattern c: the regulation excerpt in a side panel, without leaving the review. At ≥1280px the panel
// is non-modal and the page beside it stays usable; below that it is a modal dialog with the scrim.
export function CitationPanel({
  pluginId,
  citation,
  requirementId,
  opener,
  onClose,
}: {
  pluginId: string;
  /** The finding's requirement, so "Why this applies" can name it. */
  requirementId?: string;
  citation: Citation | null;
  opener: HTMLElement | null;
  onClose: () => void;
}) {
  const wide = useMediaQuery(WIDE);
  const titleRef = useRef<HTMLHeadingElement>(null);
  return (
    <Sheet open={citation !== null} onOpenChange={(open) => !open && onClose()} modal={!wide}>
      {citation && (
        <SheetContent
          modal={!wide}
          aria-describedby={undefined}
          onOpenAutoFocus={(e) => {
            e.preventDefault();
            titleRef.current?.focus();
          }}
          onCloseAutoFocus={(e) => {
            e.preventDefault();
            opener?.focus();
          }}
          onInteractOutside={(e) => wide && e.preventDefault()}
        >
          <SheetHeader>
            <p className="text-body-sm-medium text-ink-muted">{citationSource(citation)}</p>
            <SheetTitle ref={titleRef}>{citation.ruleName}</SheetTitle>
            <SheetDescription>
              Rule {citation.ruleId} · {citation.sectionLabel}
            </SheetDescription>
          </SheetHeader>
          <PassageBody pluginId={pluginId} chunkId={citation.chunkId} requirementId={requirementId} policy={citation.scope === "ORG"} />
        </SheetContent>
      )}
    </Sheet>
  );
}

function PassageBody({ pluginId, chunkId, requirementId, policy }: { pluginId: string; chunkId: string; requirementId?: string; policy: boolean }) {
  const p = useLoad((api) => api.getPassage(pluginId, chunkId, requirementId), [pluginId, chunkId, requirementId]);
  if (p.state === "loading") return <LoadingRows rows={3} label="Loading the regulation" />;
  if (p.state === "error")
    return (
      <ErrorState title="We couldn't load this regulation." action={<Button onClick={p.reload}>Try again</Button>}>
        The issue and its rule are still shown in the list.
      </ErrorState>
    );
  const passage = p.data;
  return (
    <div className="grid gap-md">
      <p className="text-body-sm text-ink-muted">
        Source: {passage.source}
        {passage.version ? ` · ${passage.version}` : ""}
      </p>
      <div className="grid max-w-[680px] gap-sm">
        {passage.paragraphs.map((para, i) =>
          i === passage.highlight ? (
            <p key={i}>
              <mark className="bg-highlight text-ink">{para}</mark>
            </p>
          ) : (
            <p key={i}>{para}</p>
          ),
        )}
      </div>
      <div className="grid gap-xs border-t border-hairline pt-md">
        <p className="text-body-medium">Why this applies</p>
        <p>{passage.whyApplies}</p>
      </div>
      {passage.fullTextUrl && !policy && (
        <a href={passage.fullTextUrl} target="_blank" rel="noreferrer">
          Open full regulation (opens in a new tab)
        </a>
      )}
    </div>
  );
}

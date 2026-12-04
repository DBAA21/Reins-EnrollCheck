import { useEffect, useMemo } from "react";
import { ArrowLeft, ArrowRight, Download, FileQuestion } from "lucide-react";
import { Link, useParams, useSearchParams } from "react-router";
import type { DocumentPages, SensitiveKind } from "@/api/types";
import { useApi, useLoad } from "@/api/context";
import { PageHeader } from "@/components/AppShell";
import { MaskedValue } from "@/components/MaskedValue";
import { Notification } from "@/components/Notification";
import { EmptyState, LoadingRows } from "@/components/States";
import { Button } from "@/components/ui/button";
import { plural } from "@/lib/format";

// DESIGN.md pattern m: one document at a page, with issue quotes highlighted and sensitive ranges masked.
export function DocumentViewerPage() {
  const { packetId = "", documentId = "" } = useParams();
  const data = useLoad(
    async (api) => ({ packet: await api.getPacket(packetId), doc: await api.getDocumentPages(packetId, documentId) }),
    [packetId, documentId],
  );
  if (data.state === "loading") return <><PageHeader title="Document" /><LoadingRows rows={6} label="Loading the document" /></>;
  if (data.state === "error")
    return (
      <EmptyState icon={FileQuestion} title="We couldn't open this document" page action={<Link to={`/packets/${packetId}`}>Back to the packet</Link>}>
        It may have been removed, or the link is wrong.
      </EmptyState>
    );
  return <Viewer {...data.data} />;
}

type Segment = { text: string; highlight: boolean; issue?: string; sensitive?: SensitiveKind };

/** Splits a page's text at every highlight and sensitive boundary. */
function segments(page: DocumentPages["pages"][number]): Segment[] {
  const cuts = new Set([0, page.text.length]);
  for (const r of [...page.highlights, ...page.sensitive]) {
    cuts.add(Math.max(0, r.start));
    cuts.add(Math.min(page.text.length, r.end));
  }
  const at = [...cuts].sort((a, b) => a - b);
  const out: Segment[] = [];
  for (let i = 0; i < at.length - 1; i++) {
    const [a, b] = [at[i]!, at[i + 1]!];
    if (a === b) continue;
    const h = page.highlights.find((r) => r.start <= a && r.end >= b);
    const s = page.sensitive.find((r) => r.start <= a && r.end >= b);
    out.push({ text: page.text.slice(a, b), highlight: !!h, issue: h?.findingId, sensitive: s?.kind });
  }
  return out;
}

function Viewer({ packet, doc }: { packet: Awaited<ReturnType<ReturnType<typeof useApi>["getPacket"]>>; doc: DocumentPages }) {
  const api = useApi();
  const [params, setParams] = useSearchParams();
  const count = doc.pages.length;
  const number = Math.min(Math.max(1, Number(params.get("page")) || 1), Math.max(1, count));
  const issueId = params.get("issue");
  const issue = packet.findings.find((f) => f.findingId === issueId);
  const page = doc.pages[number - 1];
  const parts = useMemo(() => (page ? segments(page) : []), [page]);
  const finished = packet.status !== "REVIEWING" && packet.status !== "UPLOADED";

  useEffect(() => {
    if (!issueId) return;
    document.querySelector(`[data-issue="${CSS.escape(issueId)}"]`)?.scrollIntoView({ block: "center" });
  }, [issueId, number]);

  const go = (n: number) => {
    const next = new URLSearchParams(params);
    next.set("page", String(n));
    setParams(next);
  };
  const onReveal = (kind: SensitiveKind, label: string) => void api.logReveal(packet.packetId, kind, label).catch(() => {});

  return (
    <>
      <div className="pt-xl">
        <Link to={`/packets/${packet.packetId}`} className="text-body-sm">Back to {packet.applicantName}</Link>
      </div>
      <PageHeader
        title={doc.label}
        actions={
          // The server logs each download of the original as a reveal (FR-30), so the page doesn't.
          finished && (
            <Button variant="ghost" asChild>
              <a
                href={api.documentDownloadUrl(packet.packetId, doc.documentId)}
                download={doc.fileName}
                className="no-underline"
              >
                <Download aria-hidden="true" /> Download original
              </a>
            </Button>
          )
        }
      >
        <p className="text-body-sm text-ink-muted">
          File: {doc.fileName} · {plural(count, "page")}
        </p>
      </PageHeader>

      {issue && (
        <Notification tone="info" className="mb-lg max-w-[680px]" title={`Highlighted: ${issue.summary}`}
          action={<Link to={`/packets/${packet.packetId}`} className="text-body-medium">Back to the issue</Link>} />
      )}

      <nav aria-label="Pages" className="mb-lg flex max-w-[680px] items-center justify-between gap-md">
        <Button variant="secondary" type="button" disabled={number <= 1} onClick={() => go(number - 1)}>
          <ArrowLeft aria-hidden="true" /> Previous page
        </Button>
        <span aria-live="polite" className="text-body-medium tabular-nums">Page {number} of {count}</span>
        <Button variant="secondary" type="button" disabled={number >= count} onClick={() => go(number + 1)}>
          Next page <ArrowRight aria-hidden="true" />
        </Button>
      </nav>

      <article aria-label={`Page ${number}`} className="max-w-[680px] rounded-lg border border-hairline px-xl py-lg">
        {page && page.text.trim() ? (
          <p className="whitespace-pre-wrap">
            {parts.map((s, i) => {
              const body = s.sensitive ? <MaskedValue kind={s.sensitive} value={s.text} onReveal={onReveal} /> : s.text;
              return s.highlight ? (
                <mark key={i} data-issue={s.issue} className="bg-highlight text-ink">{body}</mark>
              ) : (
                <span key={i}>{body}</span>
              );
            })}
          </p>
        ) : (
          <p className="text-ink-muted">This page has no text that EnrollCheck could read.</p>
        )}
      </article>
    </>
  );
}

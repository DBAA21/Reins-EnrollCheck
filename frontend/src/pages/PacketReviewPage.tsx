import { useEffect, useState } from "react";
import { CircleCheck, Eye, FileX, SearchX } from "lucide-react";
import { Link, useNavigate, useParams } from "react-router";
import type { ApiClient } from "@/api/client";
import type { Citation, Finding, Packet, Plugin, ReviewPhase } from "@/api/types";
import { useApi, useLoad } from "@/api/context";
import { PageHeader, useActivePlugin } from "@/components/AppShell";
import { CitationPanel } from "@/components/CitationPanel";
import { FindingRow } from "@/components/FindingRow";
import { MaskedValue } from "@/components/MaskedValue";
import { Notification } from "@/components/Notification";
import { ReviewProgress } from "@/components/ReviewProgress";
import { EmptyState, ErrorState, LoadingRows } from "@/components/States";
import { StatusTag } from "@/components/StatusTag";
import { useToast } from "@/components/Toast";
import { Button } from "@/components/ui/button";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { WIDE, useMediaQuery } from "@/hooks/useMediaQuery";
import { COMPLETE, requirementStatus, shown, worst } from "@/lib/status";
import { documentName, documentsNeeded, issuesToDecide, mergeMissing } from "@/lib/labels";
import { formatDate, plural } from "@/lib/format";
import { cn } from "@/lib/utils";

export function PacketReviewPage() {
  const { packetId = "" } = useParams();
  const data = useLoad(async (api) => {
    const packet = await api.getPacket(packetId);
    const plugin = (await api.listPlugins()).find((p) => p.id === packet.pluginId) ?? null;
    return { packet, plugin };
  }, [packetId]);

  if (data.state === "loading") return <><PageHeader title="Packet" /><LoadingRows label="Loading the packet" /></>;
  if (data.state === "error")
    return (
      <EmptyState icon={SearchX} title="We couldn't find this packet" page action={<Link to="/">Back to packets</Link>}>
        It may have been removed, or the link is wrong.
      </EmptyState>
    );
  return <Review packet={data.data.packet} plugin={data.data.plugin} reload={data.reload} />;
}

function Review({ packet, plugin, reload }: { packet: Packet; plugin: Plugin | null; reload: () => void }) {
  const api = useApi();
  const toast = useToast();
  const navigate = useNavigate();
  useActivePlugin(plugin);
  const wide = useMediaQuery(WIDE);
  const [citation, setCitation] = useState<{ c: Citation; opener: HTMLElement; requirementId: string } | null>(null);
  const [phase, setPhase] = useState<ReviewPhase>(packet.phase);

  useEffect(() => {
    if (packet.status !== "REVIEWING") return;
    let poll: ReturnType<typeof setInterval> | undefined;
    const stop = api.watchReview(packet.packetId, (p) => {
      setPhase(p);
      if (p === "DONE" || p === "FAILED") reload();
      // A review that asks for approval stays in PREPARING until someone decides; the packet leaves REVIEWING
      // (NEEDS_APPROVAL) as soon as its document requests wait, so check for that.
      else if (p === "PREPARING" && !poll)
        poll = setInterval(() => {
          api.getPacket(packet.packetId).then((x) => x.status !== "REVIEWING" && reload(), () => {});
        }, 1000);
    });
    return () => {
      stop();
      clearInterval(poll);
    };
  }, [api, packet.packetId, packet.status, reload]);

  const role = plugin?.applicantRole ?? "Applicant";
  const checkedAgainst = plugin?.displayName ?? packet.pluginId;
  const onReveal = (field: Parameters<typeof api.logReveal>[1], label: string) =>
    void api.logReveal(packet.packetId, field, label).catch(() => {});

  const header = (
    <PageHeader
      title={packet.applicantName}
      actions={<Button variant="secondary" asChild><Link to={`/packets/${packet.packetId}/audit`} className="no-underline">Open audit log</Link></Button>}
    >
      <p className="text-body-sm text-ink-muted">
        Checked against: {checkedAgainst} · As of {formatDate(packet.asOfDate)}
      </p>
    </PageHeader>
  );

  if (packet.status === "REVIEWING") {
    return (
      <>
        {header}
        <ReviewProgress phase={phase} startedAt={packet.reviewStartedAt} />
      </>
    );
  }
  if (packet.status === "FAILED") {
    return (
      <>
        {header}
        <ErrorState
          title={packet.error ?? "The review stopped before it finished."}
          details={packet.error}
          action={
            <Button
              variant="primary"
              onClick={async () => {
                const { packetId } = await api.rerun(packet.packetId);
                if (packetId === packet.packetId) reload();
                else navigate(`/packets/${packetId}`);
              }}
            >
              Try again
            </Button>
          }
        >
          Your documents are saved.
        </ErrorState>
      </>
    );
  }

  const visible = packet.findings.filter(shown);
  const dismissed = packet.findings.filter((f) => f.status !== "REJECTED" && f.dismissedBy);
  // A merged row dismissed as one (the same missing document) is listed once here too.
  const dismissedRows = mergeMissing(dismissed);
  const finished = packet.status !== "UPLOADED"; // REVIEWING and FAILED returned above
  const tones = { applicant: documentsNeeded(visible), staff: issuesToDecide(visible) };
  const waiting = packet.actions.filter((a) => a.status === "PENDING_APPROVAL").length;
  const needsLook = visible.filter((f) => f.status === "UNVERIFIED");
  const regular = visible.filter((f) => f.status !== "UNVERIFIED");

  const open = (c: Citation, opener: HTMLElement, f: Finding) => setCitation({ c, opener, requirementId: f.requirementId });
  const dismiss = async (findingIds: string[], reason: string) => {
    try {
      await dismissRow(api, packet.packetId, findingIds, reason);
      toast({ tone: "success", title: "Issue dismissed. It no longer counts for this packet." });
      reload();
    } catch (e) {
      toast({ tone: "danger", title: "We couldn't dismiss this issue.", body: e instanceof Error ? e.message : undefined });
      throw e;
    }
  };
  const markReviewed = async (findingId: string, note: string) => {
    await api.markReviewed(packet.packetId, findingId, note);
    toast({ tone: "success", title: "Marked as reviewed." });
    reload();
  };
  const row = (f: Finding, showDocument = false, others: Finding[] = []) => (
    <FindingRow key={f.findingId} finding={f} others={others} packet={packet} showDocument={showDocument} onDismiss={finished ? dismiss : undefined} onOpenCitation={open} onMarkReviewed={markReviewed} onReveal={onReveal} />
  );

  return (
    <div className={cn(wide && citation && "mr-[480px]")}>
      {header}
      <section aria-label="Who has to act" className="mb-xl flex flex-wrap gap-sm">
        {tones.applicant > 0 && (
          <StatusTag status={{ label: `${role} needs to provide ${plural(tones.applicant, "document")}`, tone: "danger", icon: FileX, severity: 0 }} />
        )}
        {tones.staff > 0 && (
          <StatusTag status={{ label: `You need to decide on ${plural(tones.staff, "issue")}`, tone: "attention", icon: Eye, severity: 0 }} />
        )}
        {tones.applicant === 0 && tones.staff === 0 && <StatusTag status={COMPLETE} />}
      </section>
      {waiting > 0 && (
        <Notification
          tone="info"
          className="mb-xl"
          title={`${plural(waiting, "document request")} waiting for approval`}
          action={<Link to="/approvals" className="text-body-medium">Review in Approvals</Link>}
        />
      )}

      <Tabs defaultValue="issues">
        <TabsList aria-label="Packet sections">
          <TabsTrigger value="issues">Issues ({issueRows(visible, packet)})</TabsTrigger>
          <TabsTrigger value="requirements">Requirements ({packet.requirements.length})</TabsTrigger>
          <TabsTrigger value="documents">Documents ({packet.documents.length})</TabsTrigger>
        </TabsList>

        <TabsContent value="issues" className="grid gap-xxxl">
          {visible.length === 0 && (
            <EmptyState icon={CircleCheck} title="No issues found">
              Every requirement that applies to this packet is met.
            </EmptyState>
          )}
          {needsLook.length > 0 && (
            <section aria-labelledby="needs-look" className="grid gap-sm">
              <h2 id="needs-look" className="text-heading-sm">Needs a human look</h2>
              <p className="text-body-sm text-ink-muted">The second check still disagrees with these. Decide yourself before acting.</p>
              <ul className="overflow-hidden rounded-lg border border-hairline">{needsLook.map((f) => row(f, true))}</ul>
            </section>
          )}
          {groupByDocument(regular, packet).map((g) => (
            <section key={g.key} aria-labelledby={`g-${g.key}`} className="grid gap-sm">
              <h2 id={`g-${g.key}`} className="text-heading-sm">{g.label}</h2>
              <ul className="overflow-hidden rounded-lg border border-hairline">
                {g.missing ? mergeMissing(g.findings).map((m) => row(m.lead, false, m.others)) : g.findings.map((f) => row(f))}
              </ul>
            </section>
          ))}
          {dismissed.length > 0 && (
            <details>
              <summary className="inline-flex min-h-11 cursor-pointer items-center rounded-sm px-sm text-button hover:bg-surface-hover">
                Dismissed ({dismissedRows.length})
              </summary>
              <ul className="mt-sm overflow-hidden rounded-lg border border-hairline">
                {dismissedRows.map(({ lead: f }) => (
                  <li key={f.findingId} className="grid gap-xxs border-b border-hairline px-lg py-md last:border-b-0">
                    <span className="text-body-medium">{f.summary}</span>
                    <span className="text-body-sm text-ink-muted">
                      Dismissed by {f.dismissedBy}
                      {f.dismissReason ? `: ${f.dismissReason}` : ""}
                    </span>
                  </li>
                ))}
              </ul>
            </details>
          )}
        </TabsContent>

        <TabsContent value="requirements">
          {packet.requirements.length === 0 ? (
            <EmptyState icon={SearchX} title="No requirements were checked" />
          ) : (
            <Checklist packet={packet} />
          )}
        </TabsContent>

        <TabsContent value="documents" className="grid gap-xxl">
          <DocumentList packet={packet} />
          <section aria-labelledby="applicant" className="grid gap-sm">
            <h2 id="applicant" className="text-heading-sm">Applicant details</h2>
            <dl className="grid grid-cols-1 gap-x-xl gap-y-xs rounded-lg border border-hairline px-lg py-md md:grid-cols-[max-content_minmax(0,1fr)]">
              {packet.applicant.map((a) => (
                <div key={a.fieldId} className="contents">
                  <dt className="text-ink-muted">{a.label}</dt>
                  <dd className="mb-xs md:mb-0">
                    {a.sensitive ? <MaskedValue kind={a.sensitive} value={a.value} onReveal={onReveal} /> : a.value || "—"}
                  </dd>
                </div>
              ))}
            </dl>
          </section>
        </TabsContent>
      </Tabs>

      <CitationPanel
        pluginId={packet.pluginId}
        citation={citation?.c ?? null}
        requirementId={citation?.requirementId}
        opener={citation?.opener ?? null}
        onClose={() => setCitation(null)}
      />
    </div>
  );
}

/**
 * DESIGN.md pattern b: one list group per document, titled with its name, and one "Not in packet" group for every
 * finding that isn't about a document in the packet (its rows merge findings about the same missing document).
 */
/**
 * One row can stand for several findings about the same document (owner-confirmed): dismissing it dismisses all of
 * them in one call, all or none, so the audit log has one row and a waiting document request changes once.
 */
export function dismissRow(api: Pick<ApiClient, "dismissFindings">, packetId: string, findingIds: string[], reason: string) {
  return api.dismissFindings(packetId, findingIds, reason);
}

export function groupByDocument(findings: Finding[], packet: Packet) {
  const groups = new Map<string, { key: string; label: string; missing: boolean; findings: Finding[] }>();
  for (const f of findings) {
    const doc = packet.documents.find((d) => d.documentId === f.documentId);
    const key = doc ? `doc-${doc.documentId}` : "not-in-packet";
    if (!groups.has(key)) groups.set(key, { key, label: doc ? documentName(doc) : "Not in packet", missing: !doc, findings: [] });
    groups.get(key)!.findings.push(f);
  }
  return [...groups.values()];
}

/** The number of issue rows shown: findings about the same missing document are one row (one issue to people). */
export function issueRows(visible: Finding[], packet: Packet) {
  const needsLook = visible.filter((f) => f.status === "UNVERIFIED");
  const groups = groupByDocument(visible.filter((f) => f.status !== "UNVERIFIED"), packet);
  return needsLook.length + groups.reduce((n, g) => n + (g.missing ? mergeMissing(g.findings).length : g.findings.length), 0);
}

function Checklist({ packet }: { packet: Packet }) {
  const applies = packet.requirements.filter((r) => r.status !== "NOT_APPLICABLE");
  const notApplicable = packet.requirements.filter((r) => r.status === "NOT_APPLICABLE");
  const row = (r: Packet["requirements"][number]) => {
    const docs = r.documentIds.flatMap((id) => packet.documents.filter((d) => d.documentId === id).map(documentName));
    return (
      <li key={r.requirementId} className="flex flex-wrap items-center gap-md border-b border-hairline px-lg py-md last:border-b-0">
        <span className="min-w-0 flex-1">
          <span className="text-body-medium">{r.name}</span>
          <span className="block text-body-sm text-ink-muted">
            {r.requirementId}
            {docs.length ? ` · Looked at: ${docs.join(", ")}` : ""}
          </span>
        </span>
        <StatusTag status={requirementStatus(r.status, packet.findings.filter((f) => r.findingIds.includes(f.findingId)))} />
      </li>
    );
  };
  return (
    <div className="grid gap-xl">
      <ul className="overflow-hidden rounded-lg border border-hairline">{applies.map(row)}</ul>
      {notApplicable.length > 0 && (
        <details>
          <summary className="inline-flex min-h-11 cursor-pointer items-center rounded-sm px-sm text-button hover:bg-surface-hover">
            Not applicable ({notApplicable.length})
          </summary>
          <ul className="mt-sm overflow-hidden rounded-lg border border-hairline">{notApplicable.map(row)}</ul>
        </details>
      )}
    </div>
  );
}

/** Documents tab: one row per document; its name is a link to the document viewer (pattern m), as evidence links are. */
export function DocumentList({ packet }: { packet: Packet }) {
  return (
    <ul className="overflow-hidden rounded-lg border border-hairline">
      {packet.documents.map((d) => {
        const status = worst(packet.findings.filter((f) => f.documentId === d.documentId)) ?? COMPLETE;
        return (
          <li key={d.documentId} className="flex flex-wrap items-center gap-md border-b border-hairline px-lg py-md last:border-b-0">
            <span className="min-w-0 flex-1">
              <Link to={`/packets/${packet.packetId}/documents/${d.documentId}`} className="text-body-medium">
                {documentName(d)}
              </Link>
              <span className="block text-body-sm text-ink-muted">
                {d.fileName} · {plural(d.pages, "page")}
              </span>
            </span>
            <StatusTag status={status} />
          </li>
        );
      })}
    </ul>
  );
}

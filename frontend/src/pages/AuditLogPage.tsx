import { FileText } from "lucide-react";
import { Link, useParams } from "react-router";
import { useApi, useLoad } from "@/api/context";
import { AuditTimeline } from "@/components/AuditTimeline";
import { PageHeader, useActivePlugin } from "@/components/AppShell";
import { EmptyState, ErrorState, LoadingRows } from "@/components/States";
import { Button } from "@/components/ui/button";

export function AuditLogPage() {
  const { packetId = "" } = useParams();
  const api = useApi();
  const data = useLoad(async (a) => {
    const packet = await a.getPacket(packetId);
    const plugin = (await a.listPlugins()).find((p) => p.id === packet.pluginId) ?? null;
    return { packet, plugin, events: await a.getAudit(packetId) };
  }, [packetId]);
  useActivePlugin(data.state === "ready" ? data.data.plugin : null);

  if (data.state === "loading") return <><PageHeader title="Audit log" /><LoadingRows rows={6} label="Loading the audit log" /></>;
  if (data.state === "error")
    return (
      <>
        <PageHeader title="Audit log" />
        <ErrorState title="We couldn't load the audit log." action={<Button onClick={data.reload}>Try again</Button>}>
          The packet and its issues are not affected.
        </ErrorState>
      </>
    );
  const { packet, events } = data.data;
  return (
    <>
      <PageHeader title="Audit log">
        <p className="text-ink-muted">
          Every step and decision for <Link to={`/packets/${packet.packetId}`}>{packet.applicantName}</Link>, in order.
        </p>
      </PageHeader>
      {events.length === 0 ? (
        <EmptyState icon={FileText} title="No events yet">This review hasn't logged any steps.</EmptyState>
      ) : (
        <AuditTimeline events={events} findings={packet.findings} downloadUrl={api.auditDownloadUrl(packet.packetId)} />
      )}
    </>
  );
}

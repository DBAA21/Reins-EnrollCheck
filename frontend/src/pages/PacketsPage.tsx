import { Inbox } from "lucide-react";
import { Link } from "react-router";
import { useLoad } from "@/api/context";
import { PageHeader } from "@/components/AppShell";
import { EmptyState, ErrorState, LoadingRows } from "@/components/States";
import { StatusTag } from "@/components/StatusTag";
import { Button } from "@/components/ui/button";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { PACKET_STATUS } from "@/lib/status";
import { formatDateTime, plural } from "@/lib/format";

export function PacketsPage() {
  const data = useLoad(async (api) => ({ packets: await api.listPackets(), plugins: await api.listPlugins() }), []);
  return (
    <>
      <PageHeader title="Packets" actions={<Button variant="primary" asChild><Link to="/new" className="no-underline">New packet</Link></Button>} />
      {data.state === "loading" && <LoadingRows label="Loading packets" />}
      {data.state === "error" && (
        <ErrorState title="We couldn't load the packets." action={<Button onClick={data.reload}>Try again</Button>} />
      )}
      {data.state === "ready" &&
        (data.data.packets.length === 0 ? (
          <EmptyState icon={Inbox} title="No packets yet" action={<Button variant="primary" asChild><Link to="/new" className="no-underline">New packet</Link></Button>}>
            Upload a packet to start a review.
          </EmptyState>
        ) : (
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Applicant</TableHead>
                <TableHead>Checklist</TableHead>
                <TableHead>Status</TableHead>
                <TableHead>Who has to act</TableHead>
                <TableHead>Uploaded</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {data.data.packets.map((p) => {
                const plugin = data.data.plugins.find((x) => x.id === p.pluginId);
                const role = plugin?.applicantRole ?? "Applicant";
                const who = [
                  p.needsApplicant ? `${role}: ${plural(p.needsApplicant, "document")}` : "",
                  p.needsStaff ? `Staff: ${plural(p.needsStaff, "issue")}` : "",
                ].filter(Boolean);
                return (
                  <TableRow key={p.packetId}>
                    <TableCell>
                      <Link to={`/packets/${p.packetId}`}>{p.applicantName}</Link>
                    </TableCell>
                    <TableCell>{plugin?.displayName ?? p.pluginId}</TableCell>
                    <TableCell>
                      <StatusTag status={PACKET_STATUS[p.status]} />
                    </TableCell>
                    <TableCell>{who.length ? who.join(" · ") : "Nobody"}</TableCell>
                    <TableCell className="text-body-sm text-ink-muted tabular-nums">{formatDateTime(p.createdAt)}</TableCell>
                  </TableRow>
                );
              })}
            </TableBody>
          </Table>
        ))}
    </>
  );
}

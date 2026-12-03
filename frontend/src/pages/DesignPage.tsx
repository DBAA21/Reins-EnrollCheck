import { useState } from "react";
import { Inbox } from "lucide-react";
import type { Action, AuditEvent, Packet, Plugin } from "@/api/types";
import { ApprovalCard } from "@/components/ApprovalCard";
import { AuditTimeline } from "@/components/AuditTimeline";
import { PageHeader } from "@/components/AppShell";
import { FileDropzone, type PickedFile } from "@/components/FileDropzone";
import { FindingRow } from "@/components/FindingRow";
import { MaskedValue } from "@/components/MaskedValue";
import { Notification } from "@/components/Notification";
import { PluginBadge } from "@/components/PluginBadge";
import { ReviewProgress } from "@/components/ReviewProgress";
import { EmptyState, ErrorState, LoadingRows } from "@/components/States";
import { StatusTag } from "@/components/StatusTag";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Tooltip, TooltipContent, TooltipTrigger } from "@/components/ui/tooltip";
import {
  ACTION_STATUS, APPROVAL_REMINDER, COMPLETE, EXPIRING_SOON, FINDING_TYPE, NEEDS_REVIEW, NOT_APPLICABLE, NOT_CHECKED,
  NO_VALID_CITATION, PACKET_STATUS,
} from "@/lib/status";

// A visual inventory of every DESIGN.md token and component, read from the generated theme at runtime so it
// can't drift from theme.css. For review only; not linked from the app navigation.
const COLORS = [
  "primary", "primary-hover", "primary-pressed", "on-primary", "ink", "ink-muted", "canvas", "surface", "surface-hover",
  "surface-selected", "hairline", "border-control", "focus", "highlight", "overlay-scrim", "danger-fg", "danger-bg",
  "attention-fg", "attention-bg", "success-fg", "success-bg", "warning-fg", "warning-bg", "neutral-fg", "neutral-bg",
  "info-fg", "info-bg", "caution-fg", "caution-bg",
];
const TYPE = ["heading-lg", "heading-md", "heading-sm", "body", "body-medium", "body-sm", "body-sm-medium", "button", "code"];
const SPACING = ["xxs", "xs", "sm", "md", "lg", "xl", "xxl", "xxxl", "section-sm"];
const RADII = ["none", "xs", "sm", "md", "lg", "full"];

const css = (name: string) =>
  typeof window === "undefined" ? "" : getComputedStyle(document.documentElement).getPropertyValue(name).trim();

const samplePlugin: Plugin = {
  id: "sample", displayName: "Sample checklist (design page)", shortName: "Sample", applicantFields: [], documentTypes: [
    { id: "t1", label: "Sample form A" }, { id: "t2", label: "Sample form B" },
  ], upload: { accept: [".pdf", ".txt", ".md", ".zip"], maxBytes: 20 * 1024 * 1024 },
};
const samplePacket: Packet = {
  packetId: "pk-design", pluginId: "sample", sessionId: "s-design", applicantName: "Sample Person", status: "DONE",
  needsApplicant: 1, needsStaff: 1, createdAt: "2026-12-02T15:00:00Z", asOfDate: "2026-12-01", phase: "DONE", applicant: [],
  documents: [{ documentId: "d1", typeId: "t1", label: "Sample form A", fileName: "a.pdf", pages: 2 }],
  requirements: [], actions: [],
  findings: [
    {
      findingId: "f-a", requirementId: "R-1", type: "UNSIGNED", status: "VERIFIED", summary: "The signature is missing on sample form A.",
      documentId: "d1", citations: [{ ruleId: "R-1", ruleName: "Sample rule", chunkId: "x", sectionLabel: "Sample section 1", resolves: true }],
      evidence: [{ documentId: "d1", page: 2, field: "signature" }],
    },
    {
      findingId: "f-b", requirementId: "R-2", type: "INCONSISTENT", status: "UNVERIFIED", summary: "The date of birth differs between forms.",
      documentId: "d1", citations: [], evidence: [{ documentId: "d1", page: 1, quote: "01/02/2020", sensitive: "dob" }],
      verdictReason: "The difference may be a typing error.",
    },
  ],
};
const sampleAction: Action = {
  actionId: "a-design", packetId: "pk-design", pluginId: "sample", applicantName: "Sample Person", actionType: "document-request",
  recipientRole: "Applicant", recipientName: "Sample Person", recipientEmail: "sample@example.org", subject: "One document needed",
  body: "Hello,\n\nPlease sign sample form A and return it.\n\nThank you.", findingIds: ["f-a"], status: "PENDING_APPROVAL",
  createdAt: "2026-12-02T15:00:00Z", approvalReminders: 1, maxApprovalReminders: 2,
};
const sampleEvents: AuditEvent[] = [
  { seq: 1, timestamp: "2026-12-02T15:00:00Z", actor: "SessionActor", eventType: "SESSION_STARTED", summary: "Review of packet pk-design", payload: { packetId: "pk-design" } },
  { seq: 2, timestamp: "2026-12-02T15:00:05Z", actor: "JudgeActor", eventType: "VERDICT", summary: "Double-checked issue f-a", payload: { status: "VERIFIED" } },
  { seq: 3, timestamp: "2026-12-02T15:01:00Z", actor: "WebApprover", eventType: "APPROVAL_DECIDED", summary: "Approved document request a-design", user: "Sam Rivera", payload: {} },
];

function Section({ id, title, children }: { id: string; title: string; children: React.ReactNode }) {
  return (
    <section aria-labelledby={id} className="grid gap-md border-t border-hairline pt-xxl">
      <h2 id={id} className="text-heading-md">{title}</h2>
      {children}
    </section>
  );
}

export function DesignPage() {
  const [files, setFiles] = useState<PickedFile[]>([]);
  return (
    <div className="grid gap-xxxl">
      <PageHeader title="Design system">
        <p className="text-ink-muted">Every token and component from DESIGN.md, for visual review. Values are read from the generated theme.</p>
      </PageHeader>

      <Section id="colors" title="Colors">
        <ul className="grid grid-cols-[repeat(auto-fill,minmax(200px,1fr))] gap-md">
          {COLORS.map((c) => (
            <li key={c} className="grid gap-xs">
              <span className="h-14 rounded-md border border-hairline" style={{ background: `var(--color-${c})` }} aria-hidden="true" />
              <span className="text-body-sm-medium">{c}</span>
              <code className="text-code text-ink-muted">{css(`--color-${c}`)}</code>
            </li>
          ))}
        </ul>
      </Section>

      <Section id="type" title="Typography">
        <ul className="grid gap-md">
          {TYPE.map((t) => (
            <li key={t} className="grid gap-xxs">
              <span className={`text-${t} ${t === "code" ? "font-mono" : ""}`}>The physical exam is more than 12 months old.</span>
              <code className="text-code text-ink-muted">
                {t}: {css(`--text-${t}`)} / {css(`--text-${t}--line-height`)} / {css(`--text-${t}--font-weight`)}
              </code>
            </li>
          ))}
        </ul>
      </Section>

      <Section id="spacing" title="Spacing and radius">
        <ul className="grid gap-xs">
          {SPACING.map((s) => (
            <li key={s} className="flex items-center gap-md">
              <code className="w-36 text-code">spacing-{s}</code>
              <span className="h-4 bg-ink" style={{ width: `var(--spacing-${s})` }} aria-hidden="true" />
              <span className="text-body-sm text-ink-muted">{css(`--spacing-${s}`)}</span>
            </li>
          ))}
        </ul>
        <ul className="flex flex-wrap gap-md">
          {RADII.map((r) => (
            <li key={r} className="grid justify-items-center gap-xs">
              <span className="size-16 border-2 border-ink bg-surface" style={{ borderRadius: `var(--radius-${r})` }} aria-hidden="true" />
              <code className="text-code">radius-{r}</code>
            </li>
          ))}
        </ul>
      </Section>

      <Section id="buttons" title="Buttons, links and inputs">
        <div className="flex flex-wrap items-center gap-sm">
          <Button variant="primary">Approve</Button>
          <Button variant="secondary">Reject</Button>
          <Button variant="ghost">Cancel</Button>
          <Button variant="danger">Delete packet</Button>
          <Button variant="primary" disabled>Start review</Button>
          <Button variant="primary" aria-busy>Approve</Button>
          <a href="#buttons">A link</a>
          <Tooltip>
            <TooltipTrigger asChild>
              <Button variant="ghost">Hover or focus me</Button>
            </TooltipTrigger>
            <TooltipContent>A tooltip only repeats or clarifies.</TooltipContent>
          </Tooltip>
        </div>
        <div className="grid max-w-[680px] gap-lg">
          <div className="grid gap-xs">
            <Label htmlFor="d-in">Field label</Label>
            <Input id="d-in" placeholder="Placeholder" aria-describedby="d-in-help" />
            <p id="d-in-help" className="text-body-sm text-ink-muted">Helper text.</p>
          </div>
          <div className="grid gap-xs">
            <Label htmlFor="d-err">Field with an error</Label>
            <Input id="d-err" aria-invalid aria-describedby="d-err-msg" defaultValue="not an email" />
            <p id="d-err-msg" className="text-body-sm text-danger-fg">Enter an email address like name@example.org.</p>
          </div>
          <div className="grid gap-xs">
            <Label htmlFor="d-dis">Disabled field</Label>
            <Input id="d-dis" disabled defaultValue="Can't change this" />
          </div>
        </div>
      </Section>

      <Section id="statuses" title="Status tags">
        <div className="flex flex-wrap gap-xs">
          {Object.values(FINDING_TYPE).map((s) => <StatusTag key={s.label} status={s} />)}
          {[NEEDS_REVIEW, COMPLETE, NOT_APPLICABLE, NOT_CHECKED, NO_VALID_CITATION, EXPIRING_SOON].map((s) => <StatusTag key={s.label} status={s} />)}
        </div>
        <div className="flex flex-wrap gap-xs">
          {Object.values(ACTION_STATUS).map((s) => <StatusTag key={s.label} status={s} />)}
          <StatusTag status={APPROVAL_REMINDER(1, 2)} />
        </div>
        <div className="flex flex-wrap gap-xs">
          {Object.values(PACKET_STATUS).map((s) => <StatusTag key={s.label} status={s} />)}
        </div>
        <div className="flex flex-wrap gap-xs">
          <PluginBadge plugin={samplePlugin} />
        </div>
      </Section>

      <Section id="notifications" title="Notifications">
        <Notification tone="info" title="Approval reminder sent to Admin at 2:40 PM." />
        <Notification tone="caution" title="This packet changed after the review." action={<Button variant="ghost">Start review</Button>}>
          Start a new review to update the issues.
        </Notification>
        <Notification tone="success" title="Approved. The document request was saved to the outbox." />
        <Notification tone="danger" title="The review stopped.">Your documents are saved.</Notification>
      </Section>

      <Section id="issues" title="Issue rows and masking">
        <ul className="overflow-hidden rounded-lg border border-hairline">
          {samplePacket.findings.map((f) => (
            <FindingRow key={f.findingId} finding={f} packet={samplePacket} onOpenCitation={() => {}} onMarkReviewed={async () => {}} onReveal={() => {}} />
          ))}
        </ul>
        <p className="flex flex-wrap items-center gap-sm">
          SSN: <MaskedValue kind="ssn" value="900-00-1234" showLastFour />
        </p>
        <p className="flex flex-wrap items-center gap-sm">
          Health: <MaskedValue kind="health" value="Sample allergy note" />
        </p>
      </Section>

      <Section id="approval" title="Approval card">
        <ApprovalCard action={sampleAction} onDecide={async () => {}} />
      </Section>

      <Section id="audit" title="Audit timeline">
        <AuditTimeline events={sampleEvents} downloadUrl="#audit" />
      </Section>

      <Section id="upload" title="File drop zone and progress">
        <FileDropzone accept={samplePlugin.upload.accept} maxBytes={samplePlugin.upload.maxBytes} documentTypes={samplePlugin.documentTypes} files={files} onChange={setFiles} />
        <ReviewProgress phase="CHECKING" startedAt={new Date().toISOString()} />
      </Section>

      <Section id="states" title="Empty, loading and error states">
        <EmptyState icon={Inbox} title="No packets yet" action={<Button variant="primary">New packet</Button>}>Upload a packet to start a review.</EmptyState>
        <LoadingRows rows={3} label="Loading sample" />
        <ErrorState title="The review stopped because the automated review didn't respond." details="Timeout after 600 s" action={<Button variant="primary">Try again</Button>}>
          Your documents are saved.
        </ErrorState>
      </Section>
    </div>
  );
}

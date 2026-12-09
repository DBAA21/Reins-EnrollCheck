import {
  Bell, CalendarClock, CalendarX, CircleAlert, CircleArrowUp, CircleCheck, CircleDashed, CircleMinus, CircleX, Clock,
  ClockAlert, EqualNot, Eye, FileX, Inbox, Link2Off, Loader, PenLine, Shield, ShieldAlert, ShieldCheck, Upload,
  type LucideIcon,
} from "lucide-react";
import type { ActionStatus, Finding, FindingStatus, FindingType, PacketStatus, RequirementStatus } from "@/api/types";

/** DESIGN.md status tones: color says who has to act. */
export type Tone = "danger" | "attention" | "success" | "neutral" | "warning";

export interface StatusInfo {
  label: string;
  tone: Tone;
  icon: LucideIcon;
  /** Higher is more urgent (DESIGN.md pattern a, overall packet order). */
  severity: number;
}

// DESIGN.md "EnrollCheck patterns" i: finding type → status tag.
export const FINDING_TYPE: Record<FindingType, StatusInfo> = {
  MISSING: { label: "Missing", tone: "danger", icon: FileX, severity: 7 },
  EXPIRED: { label: "Expired", tone: "danger", icon: CalendarX, severity: 6 },
  UNSIGNED: { label: "Needs signature", tone: "danger", icon: PenLine, severity: 5 },
  INCONSISTENT: { label: "Doesn't match", tone: "attention", icon: EqualNot, severity: 4 },
  LATE: { label: "Late", tone: "attention", icon: CalendarClock, severity: 3 },
};

export const NEEDS_REVIEW: StatusInfo = { label: "Needs review", tone: "attention", icon: Eye, severity: 2 };
export const COMPLETE: StatusInfo = { label: "Complete", tone: "success", icon: CircleCheck, severity: 1 };
export const NOT_APPLICABLE: StatusInfo = { label: "Not applicable", tone: "neutral", icon: CircleMinus, severity: 0 };
export const NOT_CHECKED: StatusInfo = { label: "Not checked", tone: "neutral", icon: CircleDashed, severity: 0 };
export const NO_VALID_CITATION: StatusInfo = { label: "No valid citation", tone: "neutral", icon: Link2Off, severity: 0 };
/** Reserved (warning tone), unmapped in v1. Shown only on the design page. */
/** DESIGN.md pattern c (UI-14): where a cited passage comes from. Words only, never a color. */
export const citationSource = (c: { scope?: "SHARED" | "ORG" }) => (c.scope === "ORG" ? "Your policy" : "Regulation");

// DESIGN.md pattern l: admin screens.
export const KNOWLEDGE_STATUS = (d: { status: "QUEUED" | "INDEXING" | "READY" | "FAILED"; passageCount: number | null }): StatusInfo =>
  d.status === "QUEUED" ? { label: "Waiting to index", tone: "neutral", icon: Clock, severity: 0 }
  : d.status === "INDEXING" ? { label: "Indexing", tone: "neutral", icon: Loader, severity: 0 }
  : d.status === "READY" ? { label: `Ready · ${d.passageCount ?? 0} ${d.passageCount === 1 ? "passage" : "passages"}`, tone: "success", icon: CircleCheck, severity: 0 }
  : { label: "Couldn't index", tone: "attention", icon: CircleAlert, severity: 0 };
export const INGEST_STATUS: Record<"READY" | "INDEXING" | "FAILED" | "NOT_INGESTED", StatusInfo> = {
  READY: { label: "Ready", tone: "success", icon: CircleCheck, severity: 0 },
  INDEXING: { label: "Ingesting", tone: "neutral", icon: Loader, severity: 0 },
  NOT_INGESTED: { label: "Not ingested", tone: "attention", icon: CircleAlert, severity: 0 },
  FAILED: { label: "Couldn't ingest", tone: "attention", icon: CircleAlert, severity: 0 },
};
/** Organizations list (DR-16): a deletion in progress, or one that stopped and needs a platform admin. */
export const DELETION_STATUS = (d: { state: "QUEUED" | "RUNNING" | "FAILED" | "DONE" }): StatusInfo =>
  d.state === "FAILED" ? { label: "Deletion stopped", tone: "attention", icon: CircleAlert, severity: 0 }
  : { label: "Deleting", tone: "neutral", icon: Loader, severity: 0 };
export const USER_DISABLED: StatusInfo = { label: "Disabled", tone: "neutral", icon: CircleMinus, severity: 0 };
export const CHECKLIST_ON: StatusInfo = { label: "On", tone: "success", icon: CircleCheck, severity: 0 };
export const CHECKLIST_OFF: StatusInfo = { label: "Off", tone: "neutral", icon: CircleMinus, severity: 0 };
export const ROLE_LABEL = { STAFF: "Staff", ORG_ADMIN: "Org admin", PLATFORM_ADMIN: "Platform admin" } as const;
export const EXPIRING_SOON: StatusInfo = { label: "Expiring soon", tone: "warning", icon: ClockAlert, severity: 0 };
export const APPROVAL_REMINDER = (n: number, of: number): StatusInfo => ({
  label: `Approval reminder ${n} of ${of}`, tone: "neutral", icon: Bell, severity: 0,
});

/** The tag a finding shows: its type, or Needs review once the second check still disagrees (FR-27). */
export function findingStatus(f: Finding): StatusInfo {
  return f.status === "UNVERIFIED" ? NEEDS_REVIEW : FINDING_TYPE[f.type];
}

/** Shown to staff: not rejected during the revise rounds, and not dismissed by a person (UI-07). */
export const shown = (f: Finding) => f.status !== "REJECTED" && !f.dismissedBy;

/** A finding is unsupported when its citation doesn't resolve (FR-28). The server decides when it says so. */
export const unsupported = (f: Finding) =>
  f.supported !== undefined ? !f.supported : f.citations.length === 0 || f.citations.every((c) => !c.resolves);

export interface SecondCheckInfo {
  label: string;
  tone: Tone;
  icon: LucideIcon;
}

// DESIGN.md pattern i: finding status → second check.
export function secondCheck(s: FindingStatus): SecondCheckInfo | null {
  switch (s) {
    case "PROPOSED":
      return { label: "Not double-checked yet", tone: "neutral", icon: Shield };
    case "VERIFIED":
      return { label: "Double-checked", tone: "success", icon: ShieldCheck };
    case "UNVERIFIED":
      return { label: "Second check still disagrees", tone: "attention", icon: ShieldAlert };
    case "REJECTED":
      return null;
  }
}

// DESIGN.md pattern i: action status → approval state.
export const ACTION_STATUS: Record<ActionStatus, StatusInfo> = {
  PROPOSED: { label: "Proposed", tone: "neutral", icon: CircleDashed, severity: 0 },
  PENDING_APPROVAL: { label: "Waiting for approval", tone: "attention", icon: Clock, severity: 0 },
  APPROVED: { label: "Approved", tone: "success", icon: CircleCheck, severity: 0 },
  EXECUTED: { label: "Saved to outbox", tone: "success", icon: Inbox, severity: 0 },
  REJECTED: { label: "Rejected", tone: "neutral", icon: CircleX, severity: 0 },
  ESCALATED: { label: "Escalated", tone: "attention", icon: CircleArrowUp, severity: 0 },
};

// DESIGN.md pattern i: packet status → packet list tag.
export const PACKET_STATUS: Record<PacketStatus, StatusInfo> = {
  UPLOADED: { label: "Uploaded", tone: "neutral", icon: Upload, severity: 0 },
  REVIEWING: { label: "Reviewing", tone: "neutral", icon: Loader, severity: 0 },
  NEEDS_APPROVAL: { label: "Needs approval", tone: "attention", icon: Clock, severity: 0 },
  DONE: { label: "Done", tone: "success", icon: CircleCheck, severity: 0 },
  FAILED: { label: "Review stopped", tone: "neutral", icon: CircleAlert, severity: 0 },
};

export function requirementStatus(status: RequirementStatus, findings: Finding[]): StatusInfo {
  switch (status) {
    case "COMPLETE":
      return COMPLETE;
    case "NOT_APPLICABLE":
      return NOT_APPLICABLE;
    case "NOT_CHECKED":
      return NOT_CHECKED;
    case "ISSUE":
      return worst(findings) ?? NEEDS_REVIEW;
  }
}

export function worst(findings: Finding[]): StatusInfo | null {
  return findings.filter(shown).map(findingStatus).sort((a, b) => b.severity - a.severity)[0] ?? null;
}

/** Shown findings by tone (DESIGN.md pattern a, who-has-to-act summary). */
export function byTone(findings: Finding[]) {
  const list = findings.filter(shown).map(findingStatus);
  return {
    applicant: list.filter((s) => s.tone === "danger").length,
    staff: list.filter((s) => s.tone === "attention").length,
  };
}

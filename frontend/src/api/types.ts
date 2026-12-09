// Domain-free API types (SPEC section 2 and the section 4 REST API). Every domain word a page shows comes from
// these values (UI-11); the frontend source itself holds none.

export type FieldType = "text" | "date" | "choice" | "email";

/** What kind of personal data a value is, so the UI can mask it (DESIGN.md pattern g, FR-29). */
export type SensitiveKind = "ssn" | "dob" | "health";

export interface ApplicantField {
  id: string;
  label: string;
  type: FieldType;
  required: boolean;
  options?: { value: string; label: string }[];
  sensitive?: SensitiveKind;
}

export interface DocumentType {
  id: string;
  label: string;
}

export interface Plugin {
  id: string;
  displayName: string;
  shortName: string;
  /** The word for the person who provides documents, e.g. "Family". Defaults to "Applicant" (DESIGN.md Known Gaps). */
  applicantRole?: string;
  applicantFields: ApplicantField[];
  documentTypes: DocumentType[];
  upload: { accept: string[]; maxBytes: number };
}

export type PacketStatus = "UPLOADED" | "REVIEWING" | "NEEDS_APPROVAL" | "DONE" | "FAILED";
export type FindingType = "MISSING" | "EXPIRED" | "UNSIGNED" | "INCONSISTENT" | "LATE";
export type FindingStatus = "PROPOSED" | "VERIFIED" | "REJECTED" | "UNVERIFIED";
export type ActionStatus = "PROPOSED" | "PENDING_APPROVAL" | "APPROVED" | "EXECUTED" | "REJECTED" | "ESCALATED";
export type RequirementStatus = "COMPLETE" | "ISSUE" | "NOT_APPLICABLE" | "NOT_CHECKED";

/** Plain-language review phases (UI-04, DESIGN.md "Loading"). */
export type ReviewPhase = "READING" | "LOOKING_UP" | "CHECKING" | "DOUBLE_CHECKING" | "PREPARING" | "DONE" | "FAILED";

export interface PacketSummary {
  packetId: string;
  pluginId: string;
  applicantName: string;
  status: PacketStatus;
  /** Shown findings counted by who has to act (DESIGN.md pattern a). */
  needsApplicant: number;
  needsStaff: number;
  createdAt: string;
}

export interface PacketDocument {
  documentId: string;
  typeId: string;
  label: string;
  fileName: string;
  pages: number;
}

export interface Citation {
  ruleId: string;
  ruleName: string;
  chunkId: string;
  sectionLabel: string;
  /** False when the rule isn't in the plugin or the passage isn't in the corpus (FR-28). */
  resolves: boolean;
  /** UI-14: SHARED is the checklist's regulation, ORG the organization's own policy. Missing means SHARED. */
  scope?: KnowledgeScope;
}

export type KnowledgeScope = "SHARED" | "ORG";

export interface Evidence {
  documentId: string | null;
  page: number | null;
  quote?: string;
  field?: string;
  sensitive?: SensitiveKind;
  /** For a MISSING finding: the documents that were in the packet. */
  packetDocuments?: string[];
}

export interface Finding {
  findingId: string;
  requirementId: string;
  type: FindingType;
  status: FindingStatus;
  summary: string;
  documentId: string | null;
  citations: Citation[];
  evidence: Evidence[];
  verdictReason?: string;
  /** FR-28: false when a citation doesn't resolve (computed by the server; the UI falls back to `resolves`). */
  supported?: boolean;
  /** FR-28: set when a person marked an unsupported finding as reviewed. */
  reviewedBy?: string;
  /** UI-07: set when a person dismissed the finding as wrong. A dismissed finding counts for nothing. */
  dismissedBy?: string;
  dismissReason?: string;
}

export interface RequirementResult {
  requirementId: string;
  name: string;
  status: RequirementStatus;
  findingIds: string[];
  documentIds: string[];
}

export interface ApplicantValue {
  fieldId: string;
  label: string;
  value: string;
  sensitive?: SensitiveKind;
}

export interface Packet extends PacketSummary {
  sessionId: string;
  asOfDate: string;
  applicant: ApplicantValue[];
  documents: PacketDocument[];
  requirements: RequirementResult[];
  findings: Finding[];
  actions: Action[];
  phase: ReviewPhase;
  reviewStartedAt?: string;
  error?: string;
  /** FR-26: the packet this one re-runs. */
  rerunOf?: string;
}

export interface Passage {
  chunkId: string;
  sectionLabel: string;
  source: string;
  version?: string;
  paragraphs: string[];
  /** Index into paragraphs of the cited passage, shown in evidence-highlight. */
  highlight?: number;
  whyApplies: string;
  fullTextUrl?: string;
  /** UI-14; missing means SHARED. */
  scope?: KnowledgeScope;
}

export interface Action {
  actionId: string;
  packetId: string;
  pluginId: string;
  applicantName: string;
  actionType: string;
  recipientRole: string;
  recipientName: string;
  recipientEmail: string;
  subject: string;
  body: string;
  findingIds: string[];
  status: ActionStatus;
  createdAt: string;
  approvalReminders: number;
  maxApprovalReminders: number;
  escalatesAt?: string;
  decidedBy?: string;
  decidedAt?: string;
  reason?: string;
  outboxFile?: string;
  /** True when the draft hides sensitive values (DESIGN.md pattern d). */
  hidesSensitive?: boolean;
  /** Set when the draft was edited before approval (UI-08); the server may not send it yet. */
  editedBy?: string;
  /** Only while waiting or escalated: a note for staff, shown outside the email text (it isn't part of the email). */
  staffNote?: string;
  /** ESCALATED only: why it escalated, in one plain sentence written by the server. */
  decisionNote?: string;
  /** The issues the request is based on, in `findingIds` order, named for people. */
  findingLabels?: { findingId: string; label: string }[];
}

export type AuditEventType =
  | "SESSION_STARTED"
  | "PACKET_LOADED"
  | "GRAPH_LOADED"
  | "RETRIEVAL"
  | "LLM_REQUEST"
  | "LLM_RESPONSE"
  | "TOOL_CALL"
  | "RULE_RESULT"
  | "FINDING_PROPOSED"
  | "VERDICT"
  | "ACTION_PROPOSED"
  | "APPROVAL_REQUESTED"
  | "APPROVAL_DECIDED"
  | "REMINDER"
  | "ESCALATED"
  | "ACTION_EXECUTED"
  | "FINDING_REVIEWED"
  | "VALUE_REVEALED"
  | "ERROR"
  | "BUDGET_EXCEEDED"
  | "SESSION_COMPLETED"
  | "FINDING_DISMISSED"
  /** A waiting document request now asks only about the issues left after a dismissal. */
  | "APPROVAL_REVISED"
  /** Every issue a waiting document request asked about was dismissed. */
  | "APPROVAL_WITHDRAWN";

export interface AuditEvent {
  seq: number;
  timestamp: string;
  /** Internal component name, shown only in technical details. */
  actor: string;
  eventType: AuditEventType;
  /** Plain one-line summary written by the server. */
  summary: string;
  /** Person's name for human decisions; absent for automated steps. */
  user?: string;
  latencyMs?: number;
  inputTokens?: number;
  outputTokens?: number;
  model?: string;
  /** Raw event payload. The server masks sensitive values in it (DESIGN.md pattern g); the UI shows it as is. */
  payload: unknown;
}

export interface NewPacket {
  pluginId: string;
  applicant: Record<string, string>;
  files: File[];
  documentTypes: Record<string, string>;
}

export interface Decision {
  decision: "APPROVE" | "REJECT";
  reason?: string;
  /** UI-08 edit: approve this text instead of the draft. Only with APPROVE. */
  editedDraft?: string;
}

/** GET /api/admin/users (Org admin, AC-03, AC-06). */
export interface AdminUser {
  userId: string;
  name: string;
  email: string;
  role: Exclude<Role, "PLATFORM_ADMIN">;
  active: boolean;
  lastSignInAt: string | null;
}

export interface NewUser {
  name: string;
  email: string;
  role: AdminUser["role"];
  password: string;
}

export type UserChange = Partial<Pick<AdminUser, "name" | "role" | "active">>;

/** GET /api/admin/plugins: every installed checklist with this organization's state (PI-01). */
export interface AdminPlugin {
  pluginId: string;
  displayName: string;
  enabled: boolean;
}

/** The three roles (requirements section 4, DESIGN.md pattern k). */
export type Role = "PLATFORM_ADMIN" | "ORG_ADMIN" | "STAFF";

/** GET /api/me. Every id is an opaque string (UUIDs on the server). */
export interface CurrentUser {
  userId: string;
  name: string;
  email: string;
  role: Role;
  /**
   * Null only for a platform admin, who belongs to no organization. `timeZone`: the organization's IANA zone (DR-17);
   * every time is shown in it. Optional so an older server still works (times then follow the browser).
   */
  organization: { orgId: string; name: string; timeZone?: string } | null;
}

/** GET /api/admin/knowledge: one of the organization's policy documents (KL-01, KL-02, DR-12). */
export interface KnowledgeDoc {
  documentId: string;
  pluginId: string;
  fileName: string;
  sizeBytes: number;
  uploadedAt: string;
  uploadedBy: string;
  status: "QUEUED" | "INDEXING" | "READY" | "FAILED";
  passageCount: number | null;
  /** One plain sentence, only when FAILED. */
  error?: string;
}

/** GET /api/platform/organizations (platform admin; no organization data beyond counts, TI-07). */
export interface Organization {
  orgId: string;
  name: string;
  createdAt: string;
  userCount: number;
  enabledPluginIds: string[];
}

export interface NewOrganization {
  name: string;
  admin: { name: string; email: string; password: string };
}

/** GET /api/platform/plugins: installed checklists and their shared-regulation ingest (KL-06). */
export interface PlatformPlugin {
  pluginId: string;
  displayName: string;
  version: string;
  sharedPassageCount: number;
  ingest: { status: "READY" | "INDEXING" | "FAILED" | "NOT_INGESTED"; finishedAt: string | null; error?: string };
}

/** GET /api/platform/usage?month=YYYY-MM: one row per organization for a UTC calendar month (DR-15). */
export interface OrganizationUsage {
  orgId: string;
  name: string;
  month: string;
  reviews: number;
  llmCalls: number;
  inputTokens: number;
  outputTokens: number;
}

/**
 * /api/platform/organizations/deletions (DR-16): a deletion job and, once DONE, its record. State, step, times,
 * a fixed error sentence and counts per place (table names, `graph_nodes`, `files`); no organization data (TI-07).
 */
export interface OrganizationDeletion {
  jobId: string;
  orgId: string;
  state: "QUEUED" | "RUNNING" | "FAILED" | "DONE";
  step: "DRAIN" | "GRAPH" | "FILES" | "DATABASE" | "VERIFY" | "SETTLE" | "DONE";
  attempts: number;
  requestedAt: string;
  updatedAt: string | null;
  finishedAt: string | null;
  lastError: string | null;
  counts: Record<string, number>;
}

/** GET /api/packets/{id}/documents/{docId}/pages (DESIGN.md pattern m). Offsets are into a page's text. */
export interface DocumentPages {
  documentId: string;
  typeId: string;
  label: string;
  fileName: string;
  pages: {
    number: number;
    text: string;
    highlights: { findingId: string; start: number; end: number }[];
    sensitive: { start: number; end: number; kind: SensitiveKind }[];
  }[];
}

/** GET /api/admin/requirements (KL-04, KL-05). Check summaries are written by the server (UI-11). */
export interface RequirementGroup {
  pluginId: string;
  requirements: RequirementView[];
}

export interface RequirementView {
  requirementId: string;
  description: string;
  documentType: { id: string; label: string };
  origin: "PLUGIN" | "ORG";
  overrideId?: string;
  policyChunkId?: string;
  checks: CheckView[];
}

export type LimitUnit = "days" | "businessDays" | "months";

export interface CheckView {
  kind: "presence" | "signature" | "expiry" | "deadline" | "consistency";
  summary: string;
  /** Only on a check an organization can tighten. `value` is the effective one. */
  limit?: { value: number; unit: LimitUnit; pluginValue: number; overrideId?: string; policyChunkId?: string };
}

export type RequirementChange =
  | { type: "TIGHTEN"; pluginId: string; requirementId: string; checkIndex: number; value: number; policyChunkId: string }
  | { type: "ADD"; pluginId: string; description: string; documentType: string; policyChunkId: string };

/** GET /api/admin/knowledge/passages: the organization's READY policy passages, for citing a change. */
export interface OrgPassage {
  chunkId: string;
  documentId: string;
  fileName: string;
  sectionLabel: string;
  preview: string;
}

/** GET, PUT /api/admin/settings. */
export interface OrgSettings {
  organizationName: string;
  emailSenderName: string;
  escalationContact: { name: string; email: string };
  timeZone: string;
}

export type ModelRole = "REVIEWER" | "JUDGE";
export type ModelProvider = "ANTHROPIC" | "OPENAI_COMPATIBLE";

export interface ModelCapabilities {
  toolCalling: boolean;
  jsonSchemaOutput: boolean;
  samplingParams: boolean;
}

/** A saved connection. The key is never sent to the browser, only whether one is saved (LM-07). */
export interface ModelConnection {
  provider: ModelProvider;
  /** Null for an Anthropic connection, which always uses Anthropic's own address. */
  baseUrl?: string | null;
  modelId: string;
  keySet: boolean;
  capabilities: ModelCapabilities;
  testedAt: string;
}

export interface ModelConnections {
  platformDefault: { provider: ModelProvider; modelId: string };
  roles: { role: ModelRole; connection: ModelConnection | null }[];
}

export interface ConnectionInput {
  provider: ModelProvider;
  baseUrl?: string;
  modelId: string;
  /** Omitted to keep the saved key, which works only while provider and base URL are unchanged. */
  apiKey?: string;
}

export interface ConnectionTest {
  ok: boolean;
  capabilities: ModelCapabilities;
  problems: string[];
}

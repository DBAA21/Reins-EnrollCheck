// SYNTHETIC MOCK DATA. Every person, number, email and document below is made up (SPEC NFR-08); none is real.
// This file stands in for what the server and the plugins will send through the API, so it is the only place in
// the frontend that holds domain words (UI-11). scripts/check-domain-words.mjs exempts this folder only.
// Regulation excerpts are placeholder text written for the demo, not the regulations' wording.
import type { Action, AdminUser, AuditEvent, CurrentUser, KnowledgeDoc, ModelConnections, OrgPassage, OrgSettings, Organization, Packet, Passage, PlatformPlugin, Plugin, RequirementGroup } from "@/api/types";

export const plugins: Plugin[] = [
  {
    id: "daycare-ma",
    displayName: "Childcare enrollment (Massachusetts)",
    shortName: "Childcare (MA)",
    applicantRole: "Family",
    applicantFields: [
      { id: "childName", label: "Child's name", type: "text", required: true },
      { id: "dateOfBirth", label: "Date of birth", type: "date", required: true, sensitive: "dob" },
      { id: "startDate", label: "Enrollment start date", type: "date", required: true },
      { id: "guardianName", label: "Parent or guardian name", type: "text", required: true },
      { id: "guardianEmail", label: "Parent or guardian email", type: "email", required: true },
    ],
    documentTypes: [
      { id: "immunization-record", label: "Immunization record" },
      { id: "physical-exam", label: "Physical examination statement" },
      { id: "face-sheet", label: "Child face sheet with emergency contacts" },
      { id: "enrollment-consents", label: "Parent enrollment agreement and consents" },
    ],
    upload: { accept: [".pdf", ".txt", ".md", ".zip"], maxBytes: 20 * 1024 * 1024 },
  },
  {
    id: "onboarding-ma",
    displayName: "Employee onboarding (Massachusetts)",
    shortName: "Onboarding (MA)",
    applicantRole: "Employee",
    applicantFields: [
      { id: "employeeName", label: "Employee name", type: "text", required: true },
      { id: "dateOfBirth", label: "Date of birth", type: "date", required: true, sensitive: "dob" },
      { id: "startDate", label: "First day of work", type: "date", required: true },
      { id: "email", label: "Employee email", type: "email", required: true },
    ],
    documentTypes: [
      { id: "form-i9", label: "Form I-9" },
      { id: "form-w4", label: "Form W-4" },
      { id: "form-m4", label: "Form M-4" },
      { id: "pfml-notice", label: "PFML notice acknowledgment" },
      { id: "new-hire-report", label: "New-hire report filing" },
    ],
    upload: { accept: [".pdf", ".txt", ".md", ".zip"], maxBytes: 20 * 1024 * 1024 },
  },
];

const SAMPLE = "Sample text for the demo, not the regulation's wording.";

export const passages: Record<string, Passage> = {
  "eec-606-cmr-7#7.04(7)": {
    chunkId: "eec-606-cmr-7#7.04(7)",
    sectionLabel: "606 CMR 7.04(7) Children's records",
    source: "eec-606-cmr-7",
    version: "Mass. Register #1459, 12/24/21",
    paragraphs: [
      SAMPLE,
      "A program keeps a record for each child that includes a physical examination completed within the year before admission.",
      "The record is updated each year and kept on file while the child is enrolled.",
    ],
    highlight: 1,
    whyApplies: "The packet needs a physical examination dated within 12 months of the as-of date.",
    fullTextUrl: "https://www.mass.gov/",
  },
  "eec-606-cmr-7#7.04(7)(a)": {
    chunkId: "eec-606-cmr-7#7.04(7)(a)",
    sectionLabel: "606 CMR 7.04(7)(a) Required consents",
    source: "eec-606-cmr-7",
    version: "Mass. Register #1459, 12/24/21",
    paragraphs: [SAMPLE, "A parent signs the program's written consents before the child's first day."],
    highlight: 1,
    whyApplies: "Each consent in the enrollment agreement needs a parent's signature.",
  },
  "eec-606-cmr-7#7.04(7)(a)1": {
    chunkId: "eec-606-cmr-7#7.04(7)(a)1",
    sectionLabel: "606 CMR 7.04(7)(a)1 Identifying information",
    source: "eec-606-cmr-7",
    paragraphs: [SAMPLE, "The child's name and date of birth are recorded the same way on every form."],
    highlight: 1,
    whyApplies: "The name and date of birth must match across all documents.",
  },
  "uscis-i9#section-2": {
    chunkId: "uscis-i9#section-2",
    sectionLabel: "Form I-9 instructions, Section 2",
    source: "uscis-i9-instructions",
    paragraphs: [SAMPLE, "The employer completes Section 2 within three business days of the first day of work."],
    highlight: 1,
    whyApplies: "Section 2 is dated after the third business day.",
  },
  "irs-w4#who-must-file": {
    chunkId: "irs-w4#who-must-file",
    sectionLabel: "Form W-4 instructions",
    source: "irs-w4-instructions",
    paragraphs: [SAMPLE, "Each new hire gives the employer a signed Form W-4."],
    highlight: 1,
    whyApplies: "No signed Form W-4 is in the packet.",
  },
  "org-0001#staff-handbook-2026#3.2": {
    chunkId: "org-0001#staff-handbook-2026#3.2",
    sectionLabel: "Staff handbook 3.2 Health records",
    source: "staff-handbook-2026.pdf",
    scope: "ORG",
    paragraphs: [
      "Placeholder policy text written for the demo.",
      "Before a child's first day, the front desk checks that the physical exam on file is dated within the last 12 months. An older exam is requested again from the family.",
    ],
    highlight: 1,
    whyApplies: "Your organization's handbook asks for the same 12-month window as the regulation.",
  },
};

// Times are relative to when the app loads, so the demo always shows fresh waiting times.
const now = Date.now();
const at = (minutesAgo: number) => new Date(now - minutesAgo * 60_000).toISOString();

export const packets: Packet[] = [
  {
    packetId: "pk-1001",
    pluginId: "daycare-ma",
    sessionId: "s-7f3a-sample",
    applicantName: "Avery Sample",
    status: "NEEDS_APPROVAL",
    needsApplicant: 3,
    needsStaff: 1,
    createdAt: at(95),
    asOfDate: "2026-09-01",
    phase: "DONE",
    reviewStartedAt: at(94),
    applicant: [
      { fieldId: "childName", label: "Child's name", value: "Avery Sample" },
      { fieldId: "dateOfBirth", label: "Date of birth", value: "03/14/2023", sensitive: "dob" },
      { fieldId: "startDate", label: "Enrollment start date", value: "Sep 1, 2026" },
      { fieldId: "guardianName", label: "Parent or guardian name", value: "Robin Sample" },
      { fieldId: "guardianEmail", label: "Parent or guardian email", value: "robin.sample@example.org" },
    ],
    documents: [
      { documentId: "d1", typeId: "face-sheet", label: "Child face sheet with emergency contacts", fileName: "face-sheet.pdf", pages: 2 },
      { documentId: "d2", typeId: "immunization-record", label: "Immunization record", fileName: "immunizations.pdf", pages: 1 },
      { documentId: "d3", typeId: "physical-exam", label: "Physical examination statement", fileName: "exam.pdf", pages: 2 },
      { documentId: "d4", typeId: "enrollment-consents", label: "Parent enrollment agreement and consents", fileName: "consents.pdf", pages: 4 },
    ],
    requirements: [
      { requirementId: "DC-01", name: "Immunization record on file", status: "COMPLETE", findingIds: [], documentIds: ["d2"] },
      { requirementId: "DC-02", name: "Physical exam on file, signed, within 12 months", status: "ISSUE", findingIds: ["f-1"], documentIds: ["d3"] },
      { requirementId: "DC-03", name: "Emergency contact listed", status: "ISSUE", findingIds: ["f-4"], documentIds: ["d1"] },
      { requirementId: "DC-04", name: "Consents signed by a parent", status: "ISSUE", findingIds: ["f-2"], documentIds: ["d4"] },
      { requirementId: "DC-05", name: "Name and date of birth match", status: "ISSUE", findingIds: ["f-3"], documentIds: ["d1", "d2", "d3"] },
      { requirementId: "DC-06", name: "Medication authorization (only when medication is given)", status: "NOT_APPLICABLE", findingIds: [], documentIds: [] },
    ],
    findings: [
      {
        findingId: "f-1",
        requirementId: "DC-02",
        type: "EXPIRED",
        status: "VERIFIED",
        summary: "The physical exam is more than 12 months old.",
        documentId: "d3",
        citations: [
          { ruleId: "DC-02", ruleName: "Physical exam on file", chunkId: "eec-606-cmr-7#7.04(7)", sectionLabel: "606 CMR 7.04(7) Children's records", resolves: true, scope: "SHARED" },
          { ruleId: "DC-02", ruleName: "Health records in the staff handbook", chunkId: "org-0001#staff-handbook-2026#3.2", sectionLabel: "Staff handbook 3.2 Health records", resolves: true, scope: "ORG" },
        ],
        evidence: [{ documentId: "d3", page: 1, quote: "Date of exam: 02/21/2025", field: "examDate" }],
      },
      {
        findingId: "f-2",
        requirementId: "DC-04",
        type: "UNSIGNED",
        status: "VERIFIED",
        summary: "The photo consent has no parent signature.",
        documentId: "d4",
        citations: [{ ruleId: "DC-04", ruleName: "Consents signed by a parent", chunkId: "eec-606-cmr-7#7.04(7)(a)", sectionLabel: "606 CMR 7.04(7)(a) Required consents", resolves: true }],
        evidence: [{ documentId: "d4", page: 3, field: "parentSignature" }],
      },
      {
        findingId: "f-3",
        requirementId: "DC-05",
        type: "INCONSISTENT",
        status: "UNVERIFIED",
        summary: "The date of birth on the exam form doesn't match the face sheet.",
        documentId: "d3",
        citations: [{ ruleId: "DC-05", ruleName: "Name and date of birth match", chunkId: "eec-606-cmr-7#7.04(7)(a)1", sectionLabel: "606 CMR 7.04(7)(a)1 Identifying information", resolves: true }],
        evidence: [
          { documentId: "d3", page: 1, quote: "03/41/2023", sensitive: "dob" },
          { documentId: "d1", page: 1, quote: "03/14/2023", sensitive: "dob" },
        ],
        verdictReason: "The exam form's date may be a typing error rather than a different date of birth.",
      },
      {
        findingId: "f-4",
        requirementId: "DC-03",
        type: "MISSING",
        status: "VERIFIED",
        summary: "No emergency contact phone number is listed.",
        documentId: "d1",
        citations: [{ ruleId: "DC-03X", ruleName: "Emergency contact listed", chunkId: "eec-606-cmr-7#7.99", sectionLabel: "606 CMR 7.99", resolves: false }],
        evidence: [{ documentId: "d1", page: 2, field: "emergencyPhone" }],
      },
    ],
    actions: [],
  },
  {
    packetId: "pk-1002",
    pluginId: "onboarding-ma",
    sessionId: "s-91bc-sample",
    applicantName: "Jordan Example",
    status: "DONE",
    needsApplicant: 1,
    needsStaff: 1,
    createdAt: at(400),
    asOfDate: "2026-11-20",
    phase: "DONE",
    reviewStartedAt: at(399),
    applicant: [
      { fieldId: "employeeName", label: "Employee name", value: "Jordan Example" },
      { fieldId: "dateOfBirth", label: "Date of birth", value: "07/02/1994", sensitive: "dob" },
      { fieldId: "startDate", label: "First day of work", value: "Nov 10, 2026" },
      { fieldId: "email", label: "Employee email", value: "jordan.example@example.org" },
    ],
    documents: [
      { documentId: "d1", typeId: "form-i9", label: "Form I-9", fileName: "i9.pdf", pages: 3 },
      { documentId: "d2", typeId: "form-m4", label: "Form M-4", fileName: "m4.pdf", pages: 1 },
    ],
    requirements: [
      { requirementId: "OB-02", name: "Form I-9 Section 2 by the third business day", status: "ISSUE", findingIds: ["f-1"], documentIds: ["d1"] },
      { requirementId: "OB-03", name: "Form W-4 on file and signed", status: "ISSUE", findingIds: ["f-2"], documentIds: [] },
      { requirementId: "OB-04", name: "Form M-4 on file and signed", status: "COMPLETE", findingIds: [], documentIds: ["d2"] },
    ],
    findings: [
      {
        findingId: "f-1",
        requirementId: "OB-02",
        type: "LATE",
        status: "VERIFIED",
        summary: "Section 2 of Form I-9 was completed after the third business day.",
        documentId: "d1",
        citations: [{ ruleId: "OB-02", ruleName: "Form I-9 Section 2 deadline", chunkId: "uscis-i9#section-2", sectionLabel: "Form I-9 instructions, Section 2", resolves: true }],
        evidence: [{ documentId: "d1", page: 2, quote: "Date: 11/18/2026" }],
      },
      {
        findingId: "f-2",
        requirementId: "OB-03",
        type: "MISSING",
        status: "VERIFIED",
        summary: "Form W-4 isn't in the packet.",
        documentId: null,
        citations: [{ ruleId: "OB-03", ruleName: "Form W-4 on file", chunkId: "irs-w4#who-must-file", sectionLabel: "Form W-4 instructions", resolves: true }],
        evidence: [{ documentId: null, page: null, packetDocuments: ["Form I-9", "Form M-4"] }],
      },
    ],
    actions: [],
  },
  {
    packetId: "pk-1003",
    pluginId: "daycare-ma",
    sessionId: "s-c210-sample",
    applicantName: "Riley Placeholder",
    status: "FAILED",
    needsApplicant: 0,
    needsStaff: 0,
    createdAt: at(30),
    asOfDate: "2026-12-01",
    phase: "FAILED",
    reviewStartedAt: at(29),
    error: "The review stopped because the automated review didn't respond.",
    applicant: [{ fieldId: "childName", label: "Child's name", value: "Riley Placeholder" }],
    documents: [{ documentId: "d1", typeId: "face-sheet", label: "Child face sheet with emergency contacts", fileName: "face.pdf", pages: 1 }],
    requirements: [],
    findings: [],
    actions: [],
  },
];

export const actions: Action[] = [
  {
    actionId: "a-501",
    packetId: "pk-1001",
    pluginId: "daycare-ma",
    applicantName: "Avery Sample",
    actionType: "document-request",
    recipientRole: "Parent or guardian",
    recipientName: "Robin Sample",
    recipientEmail: "robin.sample@example.org",
    subject: "Two documents needed for Avery's enrollment",
    body:
      "Dear Robin Sample,\n\nThank you for sending Avery's enrollment packet. Before Avery's first day we still need:\n\n" +
      "1. A physical exam completed within the last 12 months. The one we have is dated February 2025.\n" +
      "2. Your signature on the photo consent (page 3 of the enrollment agreement).\n\n" +
      "You can bring them to the front desk or reply to this email with a scan.\n\nThank you,\nSample Center front desk",
    findingIds: ["f-1", "f-2"],
    findingLabels: [
      { findingId: "f-1", label: "The physical exam is more than 12 months old." },
      { findingId: "f-2", label: "The photo consent has no parent signature." },
    ],
    staffNote: "This is a draft for review. Nothing is saved to the outbox until it is approved.",
    status: "PENDING_APPROVAL",
    createdAt: at(90),
    approvalReminders: 1,
    maxApprovalReminders: 2,
    escalatesAt: new Date(now + 10 * 60_000).toISOString(),
  },
  {
    actionId: "a-502",
    packetId: "pk-1002",
    pluginId: "onboarding-ma",
    applicantName: "Jordan Example",
    actionType: "document-request",
    recipientRole: "Employee",
    recipientName: "Jordan Example",
    recipientEmail: "jordan.example@example.org",
    subject: "Form W-4 needed",
    body: "Hi Jordan,\n\nWelcome aboard. We don't have your Form W-4 yet. Please sign one and return it this week.\n\nThanks,\nSample Co. HR",
    findingIds: ["f-2"],
    findingLabels: [{ findingId: "f-2", label: "Form W-4 isn't in the packet." }],
    staffNote: "This is a draft for review. Nothing is saved to the outbox until it is approved.",
    decisionNote: "No decision after 2 approval reminders. An admin needs to decide.",
    status: "ESCALATED",
    createdAt: at(380),
    approvalReminders: 2,
    maxApprovalReminders: 2,
  },
  {
    actionId: "a-498",
    packetId: "pk-1002",
    pluginId: "onboarding-ma",
    applicantName: "Jordan Example",
    actionType: "document-request",
    recipientRole: "Employee",
    recipientName: "Jordan Example",
    recipientEmail: "jordan.example@example.org",
    subject: "Form M-4 needed",
    body: "Hi Jordan,\n\nPlease sign and return Form M-4.\n\nThanks,\nSample Co. HR",
    findingIds: [],
    status: "EXECUTED",
    createdAt: at(2000),
    approvalReminders: 0,
    maxApprovalReminders: 2,
    decidedBy: "Sam Rivera",
    decidedAt: at(1990),
    outboxFile: "outbox/s-91bc-sample-a-498.txt",
  },
  {
    actionId: "a-497",
    packetId: "pk-1001",
    pluginId: "daycare-ma",
    applicantName: "Avery Sample",
    actionType: "document-request",
    recipientRole: "Parent or guardian",
    recipientName: "Robin Sample",
    recipientEmail: "robin.sample@example.org",
    subject: "Emergency contact needed",
    body: "Dear Robin Sample,\n\nPlease add an emergency contact phone number to the face sheet.\n\nThank you,\nSample Center front desk",
    findingIds: ["f-4"],
    status: "REJECTED",
    createdAt: at(80),
    approvalReminders: 0,
    maxApprovalReminders: 2,
    decidedBy: "Sam Rivera",
    decidedAt: at(70),
    reason: "We already called the family about this.",
  },
];

const t = (minutesAgo: number, seconds = 0) => new Date(now - minutesAgo * 60_000 + seconds * 1000).toISOString();

export const audit: Record<string, AuditEvent[]> = {
  "pk-1001": [
    { seq: 1, timestamp: t(94), actor: "SessionActor", eventType: "SESSION_STARTED", summary: "Review of packet pk-1001 as of Sep 1, 2026", payload: { packetId: "pk-1001", asOfDate: "2026-09-01" } },
    { seq: 2, timestamp: t(94, 2), actor: "SessionActor", eventType: "PACKET_LOADED", summary: "Read 4 documents", payload: { documents: ["d1", "d2", "d3", "d4"] } },
    { seq: 3, timestamp: t(94, 5), actor: "RetrieverActor", eventType: "RETRIEVAL", summary: "Searched the regulations for 6 requirements", latencyMs: 412, payload: { query: "requirements DC-01..DC-06", chunkIds: ["eec-606-cmr-7#7.04(7)"], scores: [0.82] } },
    { seq: 4, timestamp: t(94, 9), actor: "ReviewerActor", eventType: "LLM_REQUEST", summary: "Reading the documents", model: "claude-opus-5-5", inputTokens: 18233, outputTokens: 0, payload: { step: "REVIEWER_EXTRACT" } },
    { seq: 5, timestamp: t(93, 40), actor: "ReviewerActor", eventType: "TOOL_CALL", summary: "Recorded the fields of document d3", latencyMs: 3, payload: { tool: "record_document_fields", input: { documentId: "d3" } } },
    { seq: 6, timestamp: t(93, 41), actor: "ReviewerActor", eventType: "RULE_RESULT", summary: "Checked a requirement: DC-02 found 1 issue", payload: { ruleId: "DC-02", result: "FAIL", findingIds: ["f-1"] } },
    { seq: 7, timestamp: t(93, 50), actor: "ReviewerActor", eventType: "FINDING_PROPOSED", summary: "Issue found: Doesn't match, DC-05 (f-3)", payload: { findingId: "f-3", type: "INCONSISTENT", quote: "[hidden: date of birth]" } },
    { seq: 8, timestamp: t(93, 58), actor: "JudgeActor", eventType: "VERDICT", summary: "Double-checked issue f-1", model: "claude-opus-5-5", latencyMs: 8120, inputTokens: 9100, outputTokens: 640, payload: { findingId: "f-1", status: "VERIFIED" } },
    { seq: 9, timestamp: t(93, 59), actor: "JudgeActor", eventType: "VERDICT", summary: "Second check rejected issue f-3: the date may be a typing error. It goes to a person", payload: { findingId: "f-3", status: "UNVERIFIED", round: 2 } },
    { seq: 10, timestamp: t(92), actor: "SessionActor", eventType: "ACTION_PROPOSED", summary: "Document request to Parent or guardian proposed", payload: { actionId: "a-501", findingIds: ["f-1", "f-2"] } },
    { seq: 11, timestamp: t(92, 1), actor: "ApprovalActor", eventType: "APPROVAL_REQUESTED", summary: "Document request to Parent or guardian is waiting for approval", payload: { actionId: "a-501" } },
    { seq: 12, timestamp: t(87), actor: "ApprovalActor", eventType: "REMINDER", summary: "Approval reminder 1 of 2 to the approver", payload: { actionId: "a-501", reminder: 1, of: 2 } },
    { seq: 13, timestamp: t(70), actor: "ApprovalActor", eventType: "APPROVAL_DECIDED", summary: "Rejected the document request a-497: We already called the family about this.", user: "Sam Rivera", payload: { actionId: "a-497", decision: "REJECTED", by: "sam.rivera" } },
  ],
};

/** Synthetic people, one per role (DESIGN.md pattern k). */
export const organization = { orgId: "org-0001", name: "Maple Grove Services", timeZone: "America/New_York" };
export const users: CurrentUser[] = [
  { userId: "u-0001", name: "Sam Rivera", email: "sam.rivera@example.org", role: "STAFF", organization },
  { userId: "u-0002", name: "Jordan Lee", email: "jordan.lee@example.org", role: "ORG_ADMIN", organization },
  { userId: "u-0003", name: "Pat Quinn", email: "pat.quinn@example.org", role: "PLATFORM_ADMIN", organization: null },
];

/** The organization's accounts on the Users screen (DESIGN.md pattern l). The first two are the mock sign-ins. */
export const adminUsers: AdminUser[] = [
  { userId: "u-0001", name: "Sam Rivera", email: "sam.rivera@example.org", role: "STAFF", active: true, lastSignInAt: at(20) },
  { userId: "u-0002", name: "Jordan Lee", email: "jordan.lee@example.org", role: "ORG_ADMIN", active: true, lastSignInAt: at(5) },
  { userId: "u-0004", name: "Casey Morgan", email: "casey.morgan@example.org", role: "STAFF", active: true, lastSignInAt: null },
  { userId: "u-0005", name: "Drew Patel", email: "drew.patel@example.org", role: "STAFF", active: false, lastSignInAt: at(60 * 24 * 12) },
];

/** Checklists turned on for the organization (Admin → Checklists). */
export const enabledPlugins: string[] = plugins.map((p) => p.id);

/** The organization's own policy documents (Admin → Knowledge). */
export const knowledge: KnowledgeDoc[] = [
  { documentId: "k-0001", pluginId: "daycare-ma", fileName: "staff-handbook-2026.pdf", sizeBytes: 245_760, uploadedAt: at(60 * 24 * 6), uploadedBy: "Jordan Lee", status: "READY", passageCount: 18 },
  { documentId: "k-0002", pluginId: "daycare-ma", fileName: "illness-and-exclusion-policy.md", sizeBytes: 12_400, uploadedAt: at(60 * 24 * 2), uploadedBy: "Jordan Lee", status: "READY", passageCount: 6 },
  { documentId: "k-0003", pluginId: "daycare-ma", fileName: "scanned-intake-form.pdf", sizeBytes: 1_830_000, uploadedAt: at(60 * 3), uploadedBy: "Jordan Lee", status: "FAILED", passageCount: null, error: "This PDF has no text layer. Upload a text-based PDF, a TXT or an MD file." },
];

/** What a platform admin sees (Organizations): counts only, never organization data (TI-07). */
export const organizations: Organization[] = [
  { orgId: "org-0001", name: "Maple Grove Services", createdAt: at(60 * 24 * 40), userCount: 4, enabledPluginIds: ["daycare-ma", "onboarding-ma"] },
  { orgId: "org-0002", name: "Harbor Point Learning", createdAt: at(60 * 24 * 9), userCount: 2, enabledPluginIds: ["daycare-ma"] },
  { orgId: "org-0003", name: "Northfield Staffing Co.", createdAt: at(60 * 5), userCount: 1, enabledPluginIds: [] },
];

/** Platform → usage (DR-15): per organization, this month first, then the months before. Made-up counts. */
export const usage: Record<string, { reviews: number; llmCalls: number; inputTokens: number; outputTokens: number }[]> = {
  "org-0001": [
    { reviews: 38, llmCalls: 214, inputTokens: 1_284_300, outputTokens: 96_410 },
    { reviews: 52, llmCalls: 301, inputTokens: 1_802_950, outputTokens: 133_120 },
    { reviews: 11, llmCalls: 64, inputTokens: 371_200, outputTokens: 27_830 },
  ],
  "org-0002": [{ reviews: 6, llmCalls: 33, inputTokens: 198_040, outputTokens: 14_220 }],
};

/** In the demo, the first deletion of these organizations stops at "removing files", so "Try again" can be seen. */
export const deletionStopsOnce = ["org-0003"];

export const platformPlugins: PlatformPlugin[] = [
  { pluginId: "daycare-ma", displayName: "Childcare enrollment (Massachusetts)", version: "1.4.0", sharedPassageCount: 120, ingest: { status: "READY", finishedAt: at(60 * 24 * 3) } },
  { pluginId: "onboarding-ma", displayName: "Employee onboarding (Massachusetts)", version: "1.4.0", sharedPassageCount: 26, ingest: { status: "READY", finishedAt: at(60 * 24 * 3) } },
];

/** Page text of pk-1001's documents (document viewer). Synthetic; quotes match the issues' evidence. */
export const documentText: Record<string, string[]> = {
  "pk-1001/d1": [
    "CHILD FACE SHEET\n\nChild's name: Avery Sample\nDate of birth: 03/14/2023\nParent or guardian: Robin Sample\n\nHome address: 12 Placeholder Lane, Sampletown",
    "EMERGENCY CONTACTS\n\nContact 1: Jamie Sample (aunt)\nPhone: \n\nDoctor: Sample Pediatrics",
  ],
  "pk-1001/d2": ["IMMUNIZATION RECORD\n\nPatient: Avery Sample\nAll required doses recorded.\nCertified by: Sample Pediatrics, 10/02/2026"],
  "pk-1001/d3": [
    "PHYSICAL EXAMINATION STATEMENT\n\nChild: Avery Sample\nDate of birth: 03/41/2023\nDate of exam: 02/21/2025\n\nThe child is in good health and may take part in all program activities.",
    "Practitioner signature: Dr. Sample\nLicense: placeholder",
  ],
  "pk-1001/d4": [
    "PARENT ENROLLMENT AGREEMENT\n\nProgram hours, fees and policies are described on the following pages.",
    "FEES AND SCHEDULE\n\nPlaceholder text about fees.",
    "PHOTO CONSENT\n\nI agree that the program may take photos of my child for classroom use.\n\nParent signature: ________",
    "FIELD TRIP CONSENT\n\nParent signature: Robin Sample",
  ],
};

/** Admin → Requirements. Summaries are what the server writes from the plugin (UI-11). */
export const requirementGroups: RequirementGroup[] = [
  {
    pluginId: "daycare-ma",
    requirements: [
      {
        requirementId: "DC-01", description: "Immunization record from a health care provider with dates on file, or a valid exemption",
        documentType: { id: "immunization-record", label: "Immunization record" }, origin: "PLUGIN",
        checks: [
          { kind: "presence", summary: "Must be on file (or an exemption)" },
          { kind: "signature", summary: "Signed by the health care provider" },
          { kind: "expiry", summary: "Certified within the last 12 months", limit: { value: 12, unit: "months", pluginValue: 12 } },
        ],
      },
      {
        requirementId: "DC-02", description: "Physical examination statement on file, signed, from an exam within the last 12 months",
        documentType: { id: "physical-exam", label: "Physical examination statement" }, origin: "PLUGIN",
        checks: [
          { kind: "presence", summary: "Must be on file" },
          { kind: "signature", summary: "Signed by the practitioner" },
          { kind: "expiry", summary: "Exam within the last 12 months", limit: { value: 12, unit: "months", pluginValue: 12 } },
        ],
      },
      {
        requirementId: "DC-03", description: "At least one emergency contact listed with name and telephone number",
        documentType: { id: "emergency-contacts", label: "Child face sheet with emergency contacts" }, origin: "PLUGIN",
        checks: [{ kind: "presence", summary: "Must be on file" }],
      },
    ],
  },
  {
    pluginId: "onboarding-ma",
    requirements: [
      {
        requirementId: "OB-02", description: "Form I-9 Section 2 completed within 3 business days of the first day of work",
        documentType: { id: "form-i9", label: "Form I-9" }, origin: "PLUGIN",
        checks: [
          { kind: "presence", summary: "Must be on file" },
          { kind: "deadline", summary: "Section 2 within 3 business days of the start date", limit: { value: 3, unit: "businessDays", pluginValue: 3 } },
        ],
      },
    ],
  },
];

/** The organization's READY policy passages a requirement change can cite. */
export const policyPassages: OrgPassage[] = [
  { chunkId: "org-0001#staff-handbook-2026#3.2", documentId: "k-0001", fileName: "staff-handbook-2026.pdf", sectionLabel: "Staff handbook 3.2 Health records", preview: "Before a child's first day, the front desk checks that the physical exam on file is dated within the last 12 months." },
  { chunkId: "org-0001#staff-handbook-2026#3.4", documentId: "k-0001", fileName: "staff-handbook-2026.pdf", sectionLabel: "Staff handbook 3.4 Annual updates", preview: "Families renew health records every six months so classroom staff always have current information." },
  { chunkId: "org-0001#illness-policy#2", documentId: "k-0002", fileName: "illness-and-exclusion-policy.md", sectionLabel: "Illness policy 2 Contacts", preview: "Each child has two emergency contacts other than the parents." },
];

export const settings: OrgSettings = {
  organizationName: "Maple Grove Services",
  emailSenderName: "Maple Grove front desk",
  escalationContact: { name: "Jordan Lee", email: "jordan.lee@example.org" },
  timeZone: "America/New_York",
};

export const modelConnections: ModelConnections = {
  platformDefault: { provider: "ANTHROPIC", modelId: "platform-default-model" },
  roles: [
    { role: "REVIEWER", connection: null },
    {
      role: "JUDGE",
      connection: {
        provider: "OPENAI_COMPATIBLE", baseUrl: "https://models.example.org/v1", modelId: "in-house-checker-2",
        keySet: true, capabilities: { toolCalling: true, jsonSchemaOutput: true, samplingParams: false }, testedAt: at(60 * 24 * 4),
      },
    },
  ],
};

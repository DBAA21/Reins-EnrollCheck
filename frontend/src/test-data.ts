// Neutral test data for unit tests (no domain words, UI-11). Not used by the app.
import type { Citation, Finding, Packet } from "@/api/types";

export const citation = (over: Partial<Citation> = {}): Citation => ({
  ruleId: "R-02:presence",
  ruleName: "Signed intake form on file",
  chunkId: "rules#2",
  sectionLabel: "Rules 2(b)",
  resolves: true,
  ...over,
});

export const finding = (over: Partial<Finding> = {}): Finding => ({
  findingId: "R-02:presence#1",
  requirementId: "R-02",
  type: "MISSING",
  status: "VERIFIED",
  summary: "Intake form is missing.",
  documentId: null,
  citations: [citation()],
  evidence: [{ documentId: null, page: null, packetDocuments: ["d1", "d2"] }],
  ...over,
});

export const packet = (over: Partial<Packet> = {}): Packet => ({
  packetId: "pk-1",
  pluginId: "plugin-a",
  sessionId: "s-1",
  applicantName: "Sam Example",
  status: "DONE",
  needsApplicant: 0,
  needsStaff: 0,
  createdAt: "2026-03-01T10:00:00Z",
  asOfDate: "2026-03-01",
  applicant: [],
  // The server sends no label for a document whose type it doesn't know.
  documents: [
    { documentId: "d1", typeId: "unknown", label: null as unknown as string, fileName: "first_upload.md", pages: 1 },
    { documentId: "d2", typeId: "type-b", label: "Consent form", fileName: "consent.md", pages: 1 },
  ],
  requirements: [],
  findings: [],
  actions: [],
  phase: "DONE",
  ...over,
});

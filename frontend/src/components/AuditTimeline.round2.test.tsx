import { describe, expect, it } from "vitest";
import type { AuditEvent } from "@/api/types";
import { auditRows, rowSummary } from "./AuditTimeline";

const ev = (over: Partial<AuditEvent>): AuditEvent => ({
  seq: 1,
  timestamp: "2026-03-01T10:00:00Z",
  actor: "SessionActor",
  eventType: "FINDING_PROPOSED",
  summary: "Issue found: Contact sheet is missing.",
  payload: {},
  ...over,
});

// Demo polish round 2, item 2: the same missing document shows once in the audit log, and its label once.
describe("audit log rows", () => {
  it("shows the label once: a summary that starts with the label drops it", () => {
    expect(rowSummary(ev({}))).toBe("Contact sheet is missing.");
    expect(rowSummary(ev({ eventType: "SESSION_COMPLETED", summary: "Review finished" }))).toBe("");
    expect(rowSummary(ev({ eventType: "VERDICT", summary: "Second check confirmed issue R-03:presence#1" }), [{ findingId: "R-03:presence#1", summary: "Contact sheet is missing." }])).toBe(
      "Second check confirmed the issue “Contact sheet is missing”",
    );
  });

  it("makes back-to-back issue events that read the same one row, keeping every event", () => {
    const findings = [
      { findingId: "R-03:presence#1", summary: "Contact sheet is missing." },
      { findingId: "ORG-1:presence#1", summary: "Contact sheet is missing." },
      { findingId: "R-02:presence#1", summary: "Exam statement is missing." },
    ];
    const events = [
      ev({ seq: 1, summary: "Issue found: Exam statement is missing." }),
      ev({ seq: 2 }),
      ev({ seq: 3 }),
      ev({ seq: 4, eventType: "VERDICT", summary: "Second check confirmed issue R-02:presence#1" }),
      ev({ seq: 5, eventType: "VERDICT", summary: "Second check confirmed issue R-03:presence#1" }),
      ev({ seq: 6, eventType: "VERDICT", summary: "Second check confirmed issue ORG-1:presence#1" }),
    ];
    const rows = auditRows(events, findings);
    expect(rows.map((r) => r.map((e) => e.seq))).toEqual([[1], [2, 3], [4], [5, 6]]);
  });

  it("keeps other steps on their own rows, even when they read the same", () => {
    const lookups = [
      ev({ seq: 1, eventType: "TOOL_CALL", summary: "Looked up information", payload: { tool: "record_document_fields" } }),
      ev({ seq: 2, eventType: "TOOL_CALL", summary: "Looked up information", payload: { tool: "record_document_fields" } }),
    ];
    expect(auditRows(lookups)).toHaveLength(2);
  });

  it("does not join the same sentence when something else came between", () => {
    const events = [ev({ seq: 1 }), ev({ seq: 2, eventType: "TOOL_CALL", summary: "Looked up information" }), ev({ seq: 3 })];
    expect(auditRows(events)).toHaveLength(3);
  });
});

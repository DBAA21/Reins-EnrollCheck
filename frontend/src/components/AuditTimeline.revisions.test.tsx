import { describe, expect, it } from "vitest";
import type { AuditEvent } from "@/api/types";
import { inFilter, rowSummary } from "./AuditTimeline";

const ev = (over: Partial<AuditEvent>): AuditEvent => ({
  seq: 1,
  timestamp: "2026-03-01T10:00:00Z",
  actor: "web",
  eventType: "APPROVAL_REVISED",
  summary: "",
  payload: {},
  ...over,
});

const findings = [{ findingId: "f-2", summary: "The photo consent has no parent signature." }];

// DESIGN.md pattern e: a dismissal that changes a waiting document request.
describe("audit log: document request updated or withdrawn", () => {
  it("names the issue the updated request no longer asks about", () => {
    const e = ev({ summary: "Document request updated: it no longer asks about issue f-2", user: "Dana Lee" });
    expect(rowSummary(e, findings)).toBe("It no longer asks about the issue “The photo consent has no parent signature”");
  });

  it("says nothing was saved for a withdrawn request", () => {
    const e = ev({
      eventType: "APPROVAL_WITHDRAWN",
      summary: "Document request withdrawn: every issue it asked about was dismissed. Nothing was saved to the outbox",
    });
    expect(rowSummary(e)).toBe("Every issue it asked about was dismissed. Nothing was saved to the outbox");
  });

  it("shows both among the main steps and under Approvals", () => {
    for (const eventType of ["APPROVAL_REVISED", "APPROVAL_WITHDRAWN"] as const) {
      expect(inFilter({ eventType }, "Issues and decisions")).toBe(true);
      expect(inFilter({ eventType }, "Approvals")).toBe(true);
    }
  });
});

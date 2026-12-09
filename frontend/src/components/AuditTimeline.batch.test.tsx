import { describe, expect, it } from "vitest";
import type { AuditEvent } from "@/api/types";
import { eventSummary } from "./AuditTimeline";

const ev = (summary: string): AuditEvent => ({
  seq: 1,
  timestamp: "2026-03-01T10:00:00Z",
  actor: "web",
  eventType: "FINDING_DISMISSED",
  summary,
  user: "Sam Rivera",
  payload: {},
});

// DESIGN.md pattern e: a merged issue row dismissed as one is one row, naming a shared sentence once.
describe("audit log: a merged issue row dismissed as one", () => {
  const same = [
    { findingId: "A-01:presence#1", summary: "The consent form is missing." },
    { findingId: "A-02:presence#1", summary: "The consent form is missing." },
  ];

  it("names a sentence the issues share once", () => {
    expect(eventSummary(ev("Sam Rivera dismissed issues A-01:presence#1, A-02:presence#1: it is in the folder"), same)).toBe(
      "Sam Rivera dismissed the issue “The consent form is missing”: it is in the folder",
    );
  });

  it("lists different sentences", () => {
    const different = [same[0]!, { findingId: "B-01:signature#1", summary: "The intake form has no signature." }];
    expect(eventSummary(ev("Sam Rivera dismissed issues A-01:presence#1, B-01:signature#1: on file"), different)).toBe(
      "Sam Rivera dismissed the issues “The consent form is missing”, “The intake form has no signature”: on file",
    );
  });

  it("still names a single issue as before", () => {
    expect(eventSummary(ev("Sam Rivera dismissed issue A-01:presence#1: on file"), same)).toBe(
      "Sam Rivera dismissed the issue “The consent form is missing”: on file",
    );
  });

  it("names a shared sentence once in a document request updated after it", () => {
    const e = { ...ev("Document request updated: it no longer asks about issues A-01:presence#1, A-02:presence#1"), eventType: "APPROVAL_REVISED" as const };
    expect(eventSummary(e, same)).toBe("Document request updated: it no longer asks about the issue “The consent form is missing”");
  });

  it("leaves a list alone when it holds an issue it doesn't know, and never matches inside a longer id", () => {
    expect(eventSummary(ev("Sam Rivera dismissed issues A-01:presence#1, Z-9:presence#1: on file"), same)).toBe(
      "Sam Rivera dismissed issues “The consent form is missing”, Z-9:presence#1: on file",
    );
    expect(eventSummary(ev("Sam Rivera dismissed issues A-01:presence#10, A-02:presence#1: on file"), same)).not.toContain(
      "the issue “The consent form is missing”:",
    );
  });
});

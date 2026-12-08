import { describe, expect, it } from "vitest";
import type { AuditEvent } from "@/api/types";
import { defaultFilter, eventSummary, inFilter } from "./AuditTimeline";

const ev = (over: Partial<AuditEvent>): AuditEvent => ({
  seq: 1,
  timestamp: "2026-03-01T10:00:00Z",
  actor: "ReviewerActor",
  eventType: "TOOL_CALL",
  summary: "Looked up information",
  payload: {},
  ...over,
});

// Demo polish P6: the audit log opens on what people look for, and its rows say what happened.
describe("audit log filter", () => {
  it("opens on issues and decisions, leaving the lookup steps out", () => {
    const events = [ev({ eventType: "TOOL_CALL" }), ev({ eventType: "RULE_RESULT" }), ev({ eventType: "APPROVAL_DECIDED" })];
    expect(defaultFilter(events)).toBe("Issues and decisions");
    expect(events.filter((e) => inFilter(e, "Issues and decisions")).map((e) => e.eventType)).toEqual(["APPROVAL_DECIDED"]);
    expect(events.filter((e) => inFilter(e, "All events"))).toHaveLength(3);
  });

  it("opens on every event when none of the main ones are there", () => {
    expect(defaultFilter([ev({ eventType: "TOOL_CALL" })])).toBe("All events");
  });
});

describe("audit row summary", () => {
  it("says what a lookup step looked up", () => {
    expect(eventSummary(ev({ payload: { tool: "search_regulations", isError: false, input: { query: "signed forms" } } }))).toBe(
      "Searched the regulations for “signed forms”",
    );
    expect(eventSummary(ev({ summary: "Looked up information (it didn't work)", payload: { tool: "check_requirement", isError: true, input: { requirementId: "R-01" } } }))).toBe(
      "Ran the checks for requirement R-01 (it didn't work)",
    );
  });

  it("keeps the server's summary for a step it doesn't know, and when the server says more", () => {
    expect(eventSummary(ev({ payload: { tool: "new_tool" } }))).toBe("Looked up information");
    expect(eventSummary(ev({ summary: "Read the forms", payload: { tool: "search_regulations" } }))).toBe("Read the forms");
  });

  it("names which check of a requirement a result is about", () => {
    const met = ev({ eventType: "RULE_RESULT", summary: "Requirement R-01: met", payload: { ruleId: "R-01:presence", outcome: "PASS" } });
    const open = ev({ eventType: "RULE_RESULT", summary: "Requirement R-01: could not be checked", payload: { ruleId: "R-01:expiry", outcome: "NOT_EVALUATED" } });
    expect(eventSummary(met)).toBe("Requirement R-01: met (check: on file)");
    expect(eventSummary(open)).toBe("Requirement R-01: could not be checked (check: still valid)");
    const sent = ev({ eventType: "RULE_RESULT", summary: "Requirement R-01: met", payload: { ruleId: "R-01", checkKind: "signature", documentLabel: "Consent form" } });
    expect(eventSummary(sent)).toBe("Requirement R-01: met (check: signed, Consent form)");
  });

  it("adds nothing when the server already names the check", () => {
    const named = ev({ eventType: "RULE_RESULT", summary: "Requirement R-01, on-file check: passed", payload: { ruleId: "R-01:presence", outcome: "PASS" } });
    expect(eventSummary(named)).toBe("Requirement R-01, on-file check: passed");
  });

  it("names an issue by its sentence instead of its ID", () => {
    const verdict = ev({ eventType: "VERDICT", summary: "Second check confirmed issue R-02:presence#1", payload: {} });
    expect(eventSummary(verdict, [{ findingId: "R-02:presence#1", summary: "Intake form is missing." }])).toBe(
      "Second check confirmed the issue “Intake form is missing”",
    );
  });
});

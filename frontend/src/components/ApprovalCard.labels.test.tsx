import { renderToStaticMarkup } from "react-dom/server";
import { MemoryRouter } from "react-router";
import { describe, expect, it } from "vitest";
import type { Action } from "@/api/types";
import { ApprovalCard } from "./ApprovalCard";

const base: Action = {
  actionId: "a-1",
  packetId: "pk-1",
  pluginId: "plugin-a",
  applicantName: "Sam Example",
  actionType: "DOCUMENT_REQUEST",
  recipientRole: "contact",
  recipientName: "Pat Example",
  recipientEmail: "pat@example.org",
  subject: "Items still needed",
  body: "Hello",
  findingIds: ["R-03:presence#1", "ORG-1:presence#1", "R-02:presence#1"],
  status: "PENDING_APPROVAL",
  createdAt: "2026-03-01T10:00:00Z",
  approvalReminders: 0,
  maxApprovalReminders: 2,
};
const issues = [
  { findingId: "R-03:presence#1", summary: "Contact sheet is missing." },
  { findingId: "ORG-1:presence#1", summary: "Contact sheet is missing." },
  { findingId: "R-02:presence#1", summary: "Intake form is missing." },
];

const render = (a: Action, withIssues?: typeof issues, admin = false) =>
  renderToStaticMarkup(
    <MemoryRouter>
      <ApprovalCard action={a} issues={withIssues} canDecideEscalated={admin} onDecide={async () => {}} />
    </MemoryRouter>,
  );
const text = (html: string) => html.replace(/<[^>]+>/g, " ").replace(/\s+/g, " ");

// Demo polish P2: the issues a request is based on are named by their sentence; finding IDs stay internal.
describe("Based on", () => {
  it("names the issues, each sentence once", () => {
    const t = text(render(base, issues));
    expect(t).toContain("Based on these issues: Contact sheet is missing. Intake form is missing.");
    expect(t).not.toContain("presence");
  });

  it("links the packet with a count until the issues are known", () => {
    const html = render(base);
    expect(text(html)).toContain("Based on 3 issues in this packet");
    expect(html).toContain('href="/packets/pk-1"');
    expect(text(html)).not.toContain("presence");
  });
});

describe("an escalated request seen by Staff", () => {
  it("says when it escalated, without the system's internal name or reason", () => {
    const t = text(render({ ...base, status: "ESCALATED", decidedBy: "timer:escalation", decidedAt: "2026-03-01T10:06:00Z", reason: "no decision after 2 reminder(s); the action is not approved" }, issues));
    expect(t).toContain("Escalated at");
    expect(t).toContain("An admin needs to decide.");
    expect(t).not.toContain("timer:escalation");
    expect(t).not.toContain("reminder(s)");
  });
});

// Fields a newer server sends (demo-polish-backend): used when present, the fallbacks above otherwise.
describe("server-written notes and labels", () => {
  it("uses the server's issue labels, each once, before the packet's sentences", () => {
    const t = text(render({ ...base, findingLabels: [
      { findingId: "R-03:presence#1", label: "Contact sheet" },
      { findingId: "ORG-1:presence#1", label: "Contact sheet" },
      { findingId: "R-02:presence#1", label: "Intake form" },
    ] }, issues));
    expect(t).toContain("Based on these issues: Contact sheet Intake form");
    expect(t).not.toContain("Intake form is missing.");
    expect(t).not.toContain("presence");
  });

  it("shows the staff note outside the email text", () => {
    const note = "This is a draft for staff review. Nothing is saved to the outbox until a staff member approves it.";
    const html = render({ ...base, staffNote: note });
    expect(text(html)).toContain(note);
    const emailBox = html.match(/<div class="[^"]*whitespace-pre-wrap[^"]*">([\s\S]*?)<\/div>/)![1]!;
    expect(emailBox).toBe("Hello");
  });

  it("shows no staff note once decided", () => {
    expect(text(render({ ...base, status: "EXECUTED", staffNote: "Draft note" }))).not.toContain("Draft note");
  });

  it("shows the server's escalation note instead of composing one", () => {
    const t = text(render({ ...base, status: "ESCALATED", decidedAt: "2026-03-01T10:06:00Z", decisionNote: "No decision after 3 approval reminders. An admin needs to decide." }));
    expect(t).toContain("No decision after 3 approval reminders. An admin needs to decide.");
    expect(t).not.toContain("No decision after 2 approval reminders");
  });
});

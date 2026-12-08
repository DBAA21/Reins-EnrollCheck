import { renderToStaticMarkup } from "react-dom/server";
import { MemoryRouter } from "react-router";
import { describe, expect, it } from "vitest";
import type { Action } from "@/api/types";
import { actions } from "@/mocks/fixtures/data";
import { ApprovalCard } from "./ApprovalCard";

// DECISIONS M3 line A, plan Q2: an Org admin may still decide an ESCALATED request; Staff get 403, so for them
// the controls are hidden, not disabled (UI-15).
const escalated = actions.find((a) => a.status === "ESCALATED")!;
const waiting = actions.find((a) => a.status === "PENDING_APPROVAL")!;

function render(action: Action, canDecideEscalated?: boolean) {
  return renderToStaticMarkup(
    <MemoryRouter>
      <ApprovalCard action={action} canDecideEscalated={canDecideEscalated} onDecide={async () => {}} />
    </MemoryRouter>,
  );
}

const buttons = (html: string) => [...html.matchAll(/<button[^>]*>(.*?)<\/button>/g)].map((m) => m[1]!.replace(/<[^>]+>/g, ""));

describe("deciding an escalated document request", () => {
  it("shows Edit draft, Reject and Approve to an Org admin", () => {
    const html = render(escalated, true);
    expect(buttons(html)).toEqual(expect.arrayContaining(["Edit draft", "Reject", "Approve"]));
    expect(html).toContain("An admin needs to decide.");
  });

  it("hides the decision controls from Staff and still says why", () => {
    const html = render(escalated, false);
    expect(buttons(html)).not.toContain("Approve");
    expect(buttons(html)).not.toContain("Reject");
    expect(buttons(html)).not.toContain("Edit draft");
    expect(html).toContain("An admin needs to decide.");
  });

  it("shows the controls on a waiting request to everyone", () => {
    expect(buttons(render(waiting, false))).toEqual(expect.arrayContaining(["Edit draft", "Reject", "Approve"]));
  });
});

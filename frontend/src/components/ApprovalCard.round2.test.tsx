import { renderToStaticMarkup } from "react-dom/server";
import { MemoryRouter } from "react-router";
import { describe, expect, it } from "vitest";
import { actions } from "@/mocks/fixtures/data";
import { ApprovalCard } from "./ApprovalCard";

const text = (html: string) => html.replace(/<[^>]+>/g, " ").replace(/\s+/g, " ");

// Demo polish round 2, item 3: an escalated card says an admin decides, and nothing on it says a staff member does.
describe("escalated approval card", () => {
  it("does not contradict the escalation note", () => {
    const escalated = actions.find((a) => a.status === "ESCALATED" && a.staffNote)!;
    const t = text(renderToStaticMarkup(
      <MemoryRouter>
        <ApprovalCard action={escalated} onDecide={async () => {}} />
      </MemoryRouter>,
    ));
    expect(t).toContain("An admin needs to decide.");
    expect(t).toContain("Nothing is saved to the outbox until it is approved.");
    expect(t).not.toMatch(/staff member/i);
  });
});

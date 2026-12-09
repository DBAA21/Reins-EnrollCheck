import type { ReactNode } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { MemoryRouter } from "react-router";
import { describe, expect, it, vi } from "vitest";
import type { Finding } from "@/api/types";
import { citation, finding, packet } from "@/test-data";
import { dismissRow } from "@/pages/PacketReviewPage";
import { FindingRow } from "./FindingRow";

// The dismiss dialog needs a browser to open; here it hands its confirm callback to the test instead.
const confirms: ((reason: string) => Promise<void> | void)[] = [];
vi.mock("@/components/ReasonDialog", () => ({
  ReasonDialog: (props: { onConfirm: (reason: string) => Promise<void> | void; trigger: (open: () => void) => ReactNode }) => {
    confirms.push(props.onConfirm);
    return props.trigger(() => {});
  },
}));

function render(f: Finding, others: Finding[], onDismiss?: (ids: string[], reason: string) => Promise<void>) {
  return renderToStaticMarkup(
    <MemoryRouter>
      <FindingRow finding={f} others={others} packet={packet()} onDismiss={onDismiss} onOpenCitation={() => {}} onMarkReviewed={async () => {}} onReveal={() => {}} />
    </MemoryRouter>,
  )
    .replace(/<[^>]+>/g, "")
    .replace(/&#x27;/g, "'");
}

// Two requirements about one missing form, each citing two passages of its rule.
const first = finding({
  findingId: "A-01:presence#1",
  requirementId: "A-01",
  summary: "Form X is missing.",
  citations: [
    citation({ ruleId: "A-01:presence", ruleName: "Part 1 completed", chunkId: "x#1", sectionLabel: "Part 1 timing" }),
    citation({ ruleId: "A-01:presence", ruleName: "Part 1 completed", chunkId: "x#2", sectionLabel: "Part 1 signature" }),
  ],
});
const second = finding({
  findingId: "A-02:presence#1",
  requirementId: "A-02",
  summary: "Form X is missing.",
  citations: [
    citation({ ruleId: "A-02:presence", ruleName: "Part 2 completed", chunkId: "x#3", sectionLabel: "Part 2 timing" }),
    citation({ ruleId: "A-02:presence", ruleName: "Part 2 completed", chunkId: "x#4", sectionLabel: "Part 2 certification" }),
  ],
});

// Demo polish round 2, item 5: a merged row shows each cited rule once.
describe("merged issue row citations", () => {
  it("shows the same citation once", () => {
    const text = render(first, [second]);
    expect(text.match(/Regulation: Part 1 completed · Rule A-01/g)).toHaveLength(1);
    expect(text.match(/Regulation: Part 2 completed · Rule A-02/g)).toHaveLength(1);
    expect(text.match(/Regulation:/g)).toHaveLength(2);
  });

  it("still shows a regulation and a policy citation side by side", () => {
    const policy = finding({ findingId: "ORG-1:presence#1", summary: "Form X is missing.", citations: [citation({ ruleId: "ORG-1:presence", ruleName: "Part 1 completed", chunkId: "p#1", scope: "ORG" })] });
    const text = render(first, [policy]);
    expect(text).toContain("Regulation: Part 1 completed · Rule A-01");
    expect(text).toContain("Your policy: Part 1 completed · Rule ORG-1");
  });
});

// Owner-confirmed: "Dismiss issue" on a merged row dismisses every finding the row stands for.
describe("dismissing a merged row", () => {
  it("passes every finding of the row, with the reason", async () => {
    confirms.length = 0;
    const onDismiss = vi.fn(async () => {});
    render(first, [second], onDismiss);
    expect(confirms).toHaveLength(1);
    await confirms[0]!("Both are in the folder");
    expect(onDismiss).toHaveBeenCalledWith(["A-01:presence#1", "A-02:presence#1"], "Both are in the folder");
  });

  it("dismisses all of them on the server in one call", async () => {
    const dismissFindings = vi.fn(async () => {});
    await dismissRow({ dismissFindings }, "pk-1", ["A-01:presence#1", "A-02:presence#1"], "Both are in the folder");
    expect(dismissFindings).toHaveBeenCalledTimes(1);
    expect(dismissFindings).toHaveBeenCalledWith("pk-1", ["A-01:presence#1", "A-02:presence#1"], "Both are in the folder");
  });
});

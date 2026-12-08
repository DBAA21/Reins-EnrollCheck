import { describe, expect, it } from "vitest";
import { finding, packet } from "@/test-data";
import { groupByDocument, issueRows } from "./PacketReviewPage";

// Demo polish P3: one "Not in packet" heading for every missing document, not one per issue.
describe("issue groups", () => {
  it("puts every finding outside the packet's documents under one Not in packet group", () => {
    const p = packet();
    const groups = groupByDocument(
      [
        finding({ findingId: "a#1", summary: "Intake form is missing." }),
        finding({ findingId: "b#1", type: "EXPIRED", documentId: "d1", summary: "The upload is out of date." }),
        finding({ findingId: "c#1", summary: "Contact sheet is missing." }),
      ],
      p,
    );
    expect(groups.map((g) => g.label)).toEqual(["Not in packet", "first_upload.md"]);
    expect(groups[0]!.findings.map((f) => f.findingId)).toEqual(["a#1", "c#1"]);
    expect(groups[0]!.missing).toBe(true);
  });
});

describe("issue count on the Issues tab", () => {
  it("counts the same missing document from two requirements as one issue", () => {
    const visible = [
      finding({ findingId: "a#1", summary: "Contact sheet is missing." }),
      finding({ findingId: "b#1", summary: "Contact sheet is missing." }),
      finding({ findingId: "c#1", type: "EXPIRED", documentId: "d1", summary: "The upload is out of date." }),
      finding({ findingId: "d#1", status: "UNVERIFIED", type: "INCONSISTENT", documentId: "d2", summary: "Names differ." }),
    ];
    expect(issueRows(visible, packet())).toBe(3);
  });
});

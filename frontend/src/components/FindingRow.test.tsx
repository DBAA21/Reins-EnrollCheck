import { renderToStaticMarkup } from "react-dom/server";
import { MemoryRouter } from "react-router";
import { describe, expect, it } from "vitest";
import type { Finding } from "@/api/types";
import { citation, finding, packet } from "@/test-data";
import { FindingRow } from "./FindingRow";

function render(f: Finding, others: Finding[] = [], showDocument = false) {
  const html = renderToStaticMarkup(
    <MemoryRouter>
      <FindingRow finding={f} others={others} packet={packet()} showDocument={showDocument} onOpenCitation={() => {}} onMarkReviewed={async () => {}} onReveal={() => {}} />
    </MemoryRouter>,
  );
  return html.replace(/<[^>]+>/g, "").replace(/&quot;/g, '"').replace(/&#x27;/g, "'");
}

// Demo polish P2: no internal IDs in an issue row.
describe("issue row", () => {
  it("lists the documents it looked in by name, not by ID", () => {
    const text = render(finding());
    expect(text).toContain("Looked in: first_upload.md, Consent form");
    expect(text).not.toMatch(/\bd1\b|\bd2\b/);
  });

  it("counts documents the packet doesn't list instead of showing their IDs", () => {
    const text = render(finding({ evidence: [{ documentId: null, page: null, packetDocuments: ["d1", "d7", "d8"] }] }));
    expect(text).toContain("Looked in: first_upload.md, 2 more");
    expect(text).not.toContain("d7");
  });

  it("shows the rule ID without the internal check suffix", () => {
    const text = render(finding());
    expect(text).toContain("Rule R-02 · Rules 2(b)");
    expect(text).not.toContain("presence");
  });

  it("names a document without a type label by its file name", () => {
    const text = render(finding({ type: "EXPIRED", documentId: "d1", status: "UNVERIFIED", evidence: [] }), [], true);
    expect(text).toContain("first_upload.md");
  });
});

// Demo polish P3: the same missing document from a regulation and a policy is one row with both citations.
describe("merged issue row", () => {
  it("shows the sentence once and both citations", () => {
    const regulation = finding({ findingId: "R-03:presence#1", summary: "Contact sheet is missing.", citations: [citation({ ruleId: "R-03:presence", ruleName: "Contacts listed" })] });
    const policy = finding({
      findingId: "ORG-1:presence#1",
      summary: "Contact sheet is missing.",
      citations: [citation({ ruleId: "ORG-1:presence", ruleName: "Two contacts on file", chunkId: "org-1#p#1", scope: "ORG", sectionLabel: "Contacts" })],
    });
    const text = render(regulation, [policy]);
    expect(text.match(/Contact sheet is missing\./g)).toHaveLength(1);
    expect(text).toContain("Regulation: Contacts listed · Rule R-03");
    expect(text).toContain("Your policy: Two contacts on file · Rule ORG-1 · Contacts");
    expect(text.match(/Looked in/g)).toHaveLength(1);
  });
});

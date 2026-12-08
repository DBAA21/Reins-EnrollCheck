import { describe, expect, it } from "vitest";
import { citation, finding, packet } from "@/test-data";
import { byTone } from "./status";
import { documentName, documentNameById, documentsNeeded, excerptIndexes, issueLabels, mergeMissing, ruleRef } from "./labels";

// Demo polish P2: people see names and labels, never internal IDs.
describe("labels instead of internal IDs", () => {
  it("names a document by its type label, else its file name, never its ID", () => {
    const p = packet();
    expect(documentName(p.documents[1]!)).toBe("Consent form");
    expect(documentName(p.documents[0]!)).toBe("first_upload.md");
    expect(documentNameById(p, "d1")).toBe("first_upload.md");
    expect(documentNameById(p, "d9")).toBe("a document");
  });

  it("shows a rule ID without its internal check suffix", () => {
    expect(ruleRef("R-02:presence")).toBe("R-02");
    expect(ruleRef("ORG-1:presence")).toBe("ORG-1");
    expect(ruleRef("R-07")).toBe("R-07");
  });

  it("names the issues a document request is based on, each sentence once", () => {
    const findings = [
      finding({ findingId: "R-03:presence#1", summary: "Contact sheet is missing." }),
      finding({ findingId: "ORG-1:presence#1", summary: "Contact sheet is missing." }),
      finding({ findingId: "R-02:presence#1", summary: "Intake form is missing." }),
    ];
    expect(issueLabels(["R-03:presence#1", "ORG-1:presence#1", "R-02:presence#1", "gone#1"], findings)).toEqual([
      { findingId: "R-03:presence#1", summary: "Contact sheet is missing." },
      { findingId: "R-02:presence#1", summary: "Intake form is missing." },
    ]);
  });
});

// Demo polish P3: a regulation and an organization's policy asking for the same document are one document.
describe("the same missing document from two requirements", () => {
  const regulation = finding({ findingId: "R-03:presence#1", requirementId: "R-03", summary: "Contact sheet is missing." });
  const policy = finding({
    findingId: "ORG-1:presence#1",
    requirementId: "ORG-1",
    summary: "Contact sheet is missing.",
    citations: [citation({ ruleId: "ORG-1:presence", chunkId: "org-1#policy#1", scope: "ORG" })],
  });
  const other = finding({ findingId: "R-02:presence#1" });

  it("counts distinct documents the applicant has to provide", () => {
    expect(byTone([regulation, policy, other]).applicant).toBe(3); // the old count, one per finding
    expect(documentsNeeded([regulation, policy, other])).toBe(2);
  });

  it("counts an expired and an unsigned problem on the same document once", () => {
    const expired = finding({ findingId: "x#1", type: "EXPIRED", documentId: "d2" });
    const unsigned = finding({ findingId: "x#2", type: "UNSIGNED", documentId: "d2" });
    expect(documentsNeeded([expired, unsigned])).toBe(1);
  });

  it("doesn't count dismissed findings or ones staff decide", () => {
    expect(documentsNeeded([{ ...regulation, dismissedBy: "Sam" }, finding({ findingId: "y", type: "LATE", documentId: "d1" })])).toBe(0);
  });

  it("merges them into one row that keeps both findings", () => {
    const rows = mergeMissing([regulation, other, policy]);
    expect(rows).toHaveLength(2);
    expect(rows[0]!.lead.findingId).toBe("R-03:presence#1");
    expect(rows[0]!.others.map((f) => f.findingId)).toEqual(["ORG-1:presence#1"]);
    expect(rows[1]!.others).toEqual([]);
  });

  it("keeps an unsupported finding on its own row", () => {
    const loose = { ...policy, supported: false };
    expect(mergeMissing([regulation, loose])).toHaveLength(2);
  });
});

// Demo polish P4: a readable excerpt instead of the whole section.
describe("regulation excerpt", () => {
  const paras = ["Intro.", "General words.", "More general words.", "The intake form is signed before the first day.", "Other.", "Last."];

  it("centres on the server's highlighted paragraph", () => {
    expect(excerptIndexes(paras, 4, "")).toEqual([3, 4, 5]);
  });

  it("otherwise centres on the paragraph that shares words with the requirement", () => {
    expect(excerptIndexes(paras, undefined, "Signed intake form on file")).toEqual([2, 3, 4]);
  });

  it("otherwise shows the opening paragraphs, and a short section whole", () => {
    expect(excerptIndexes(paras, undefined, "Nothing alike")).toEqual([0, 1, 2]);
    expect(excerptIndexes(paras.slice(0, 2), undefined, "x")).toEqual([0, 1]);
  });
});

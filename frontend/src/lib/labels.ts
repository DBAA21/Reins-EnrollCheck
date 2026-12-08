import type { Finding, Packet, PacketDocument } from "@/api/types";
import { findingStatus, shown, unsupported } from "@/lib/status";

// DESIGN.md pattern h: internal IDs (check suffixes, finding IDs, document IDs, system actors) never reach the main
// text. These helpers turn the API's IDs into the labels people read, from data the API already sends.

/** A document's name for people: its type label, else its file name. Never its internal ID. */
export const documentName = (d: Pick<PacketDocument, "label" | "fileName">) => d.label || d.fileName || "Unnamed document";

/** The name of a document in this packet, or "a document" when the packet doesn't list it. */
export function documentNameById(packet: Pick<Packet, "documents">, id: string | null | undefined) {
  const d = packet.documents.find((x) => x.documentId === id);
  return d ? documentName(d) : "a document";
}

/**
 * The rule ID shown next to a citation (DESIGN.md pattern b: "Rule DC-02"). The API's rule ID can carry an internal
 * check suffix after a colon ("R-1:presence"), which is left out.
 */
export const ruleRef = (ruleId: string) => ruleId.split(":")[0]!.trim() || ruleId;

const norm = (s: string) => s.trim().replace(/\s+/g, " ").replace(/\.$/, "").toLowerCase();

/**
 * What a person has to provide for this finding, so two findings about the same document count once (who-has-to-act
 * summary) and show once. A MISSING finding names its document only in its summary, so the summary is the key; any
 * other finding that needs the applicant is about the document it points at. Null when the applicant isn't asked
 * for anything.
 */
export function neededDocumentKey(f: Finding): string | null {
  if (findingStatus(f).tone !== "danger") return null;
  if (f.type === "MISSING" || !f.documentId) return `missing:${norm(f.summary)}`;
  return `doc:${f.documentId}`;
}

/** DESIGN.md pattern a: how many distinct documents the applicant has to provide. */
export const documentsNeeded = (findings: Finding[]) =>
  new Set(findings.filter(shown).map(neededDocumentKey).filter((k): k is string => k !== null)).size;

/** How many shown findings staff have to decide on (attention tone). */
export const issuesToDecide = (findings: Finding[]) => findings.filter(shown).filter((f) => findingStatus(f).tone === "attention").length;

/**
 * Findings not tied to a document in the packet, merged so the same missing document is one row: the first finding
 * leads, the others add their citations (a regulation and an organization's policy can ask for the same document).
 * Unsupported findings stay on their own rows, since each needs its own "Mark as reviewed".
 */
export function mergeMissing(findings: Finding[]): { lead: Finding; others: Finding[] }[] {
  const rows = new Map<string, { lead: Finding; others: Finding[] }>();
  for (const f of findings) {
    const key = f.type === "MISSING" && !unsupported(f) ? `missing:${norm(f.summary)}` : `finding:${f.findingId}`;
    const row = rows.get(key);
    if (row) row.others.push(f);
    else rows.set(key, { lead: f, others: [] });
  }
  return [...rows.values()];
}

/** The issues a document request is based on, by their sentence; the same sentence is listed once. */
export function issueLabels(findingIds: string[], findings: Pick<Finding, "findingId" | "summary">[]) {
  const out: { findingId: string; summary: string }[] = [];
  for (const id of findingIds) {
    const f = findings.find((x) => x.findingId === id);
    if (!f) continue;
    if (!out.some((o) => norm(o.summary) === norm(f.summary))) out.push({ findingId: id, summary: f.summary });
  }
  return out;
}

/**
 * DESIGN.md pattern c: the part of a cited section shown first. The server's highlighted paragraph when it names
 * one; otherwise the paragraph that shares the most words with the requirement's name; otherwise the opening
 * paragraphs. Each with its neighbours, so it reads in context. Returns paragraph indexes in order.
 */
export function excerptIndexes(paragraphs: string[], highlight: number | undefined, topic: string, size = 3): number[] {
  const n = paragraphs.length;
  if (n <= size) return paragraphs.map((_, i) => i);
  const center = highlight !== undefined && highlight >= 0 && highlight < n ? highlight : bestMatch(paragraphs, topic);
  if (center < 0) return Array.from({ length: size }, (_, i) => i);
  const start = Math.max(0, Math.min(center - 1, n - size));
  return Array.from({ length: size }, (_, i) => start + i);
}

const STOP = new Set(["with", "from", "that", "this", "within", "their", "have", "each", "must", "file", "last", "into", "they", "after", "before", "under", "only", "your", "been", "were", "which", "will", "shall", "least", "other"]);
const words = (s: string) => new Set((s.toLowerCase().match(/[a-z]{4,}/g) ?? []).filter((w) => !STOP.has(w)).map((w) => w.replace(/s$/, "")));

function bestMatch(paragraphs: string[], topic: string) {
  const want = words(topic);
  let best = -1;
  let bestScore = 0;
  paragraphs.forEach((p, i) => {
    const have = words(p);
    let score = 0;
    for (const w of want) if (have.has(w)) score++;
    if (score > bestScore) {
      best = i;
      bestScore = score;
    }
  });
  return best;
}

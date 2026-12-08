import { renderToStaticMarkup } from "react-dom/server";
import { MemoryRouter } from "react-router";
import { describe, expect, it } from "vitest";
import { packets } from "@/mocks/fixtures/data";
import { DocumentList } from "./PacketReviewPage";

describe("Documents tab", () => {
  it("links each document row to the document viewer", () => {
    const packet = packets.find((p) => p.documents.length > 1)!;
    const html = renderToStaticMarkup(
      <MemoryRouter>
        <DocumentList packet={packet} />
      </MemoryRouter>,
    );
    for (const d of packet.documents) {
      expect(html).toContain(`href="/packets/${packet.packetId}/documents/${d.documentId}"`);
      expect(html).toMatch(new RegExp(`<a [^>]*href="/packets/${packet.packetId}/documents/${d.documentId}"[^>]*>${d.label}</a>`));
    }
  });
});

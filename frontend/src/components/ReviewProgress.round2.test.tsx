import { renderToStaticMarkup } from "react-dom/server";
import { describe, expect, it } from "vitest";
import { ReviewProgress } from "./ReviewProgress";

const heading = (html: string) => html.match(/<h2[^>]*>(.*?)<\/h2>/)?.[1];

// Demo polish round 2, item 4: once the review is finished, the heading says so.
describe("review progress heading", () => {
  it("says the packet is being reviewed while the review runs", () => {
    expect(heading(renderToStaticMarkup(<ReviewProgress phase="CHECKING" />))).toBe("Reviewing the packet");
  });

  it("says the review is finished once it is", () => {
    const done = renderToStaticMarkup(<ReviewProgress phase="DONE" />);
    expect(heading(done)).toBe("Review finished");
    expect(done).not.toContain("Reviewing the packet");
    const waiting = renderToStaticMarkup(<ReviewProgress phase="PREPARING" finished />);
    expect(heading(waiting)).toBe("Review finished");
    expect(waiting).not.toContain("Reviewing the packet");
    expect(waiting).toContain("Its document requests are waiting for approval.");
  });
});

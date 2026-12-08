import { renderToStaticMarkup } from "react-dom/server";
import { describe, expect, it } from "vitest";
import { HOLD_MS, ReviewProgress, resultsDelay } from "./ReviewProgress";

// Demo polish P5: a review that finishes in a blink still shows its steps checked for a moment.
describe("opening the results after a review", () => {
  it("waits briefly after a quick review", () => {
    expect(resultsDelay(0, 300, "DONE")).toBe(HOLD_MS);
    expect(resultsDelay(0, 300, "PREPARING")).toBe(HOLD_MS);
    expect(HOLD_MS).toBeGreaterThanOrEqual(1000);
  });

  it("adds no wait to a slow review or to one that stopped", () => {
    expect(resultsDelay(0, 60_000, "DONE")).toBe(0);
    expect(resultsDelay(0, 300, "FAILED")).toBe(0);
  });

  it("checks every step once the review is finished, including document requests waiting for approval", () => {
    const html = renderToStaticMarkup(<ReviewProgress phase="PREPARING" finished />);
    expect(html.match(/\(done\)/g)).toHaveLength(5);
    expect(html).not.toContain("(in progress)");
    expect(html).toContain("Review finished. Its document requests are waiting for approval.");
  });

  it("still marks the current step as in progress while the review runs", () => {
    const html = renderToStaticMarkup(<ReviewProgress phase="PREPARING" />);
    expect(html.match(/\(done\)/g)).toHaveLength(4);
    expect(html).toContain("(in progress)");
  });
});

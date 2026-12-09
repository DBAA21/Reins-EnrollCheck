import { afterEach, describe, expect, it, vi } from "vitest";
import { HttpApiClient } from "./http-client";

afterEach(() => vi.unstubAllGlobals());

// A merged issue row is one call: the first id in the path, every id in the body.
describe("http client: dismissing several issues", () => {
  it("posts once to the first issue's dismiss endpoint with every id", async () => {
    vi.stubGlobal("document", { cookie: "" });
    const fetch = vi.fn(async () => new Response(null, { status: 204 }));
    vi.stubGlobal("fetch", fetch);
    await new HttpApiClient().dismissFindings("pk-1", ["A-01:presence#1", "A-02:presence#1"], "on file");
    expect(fetch).toHaveBeenCalledTimes(1);
    const [path, init] = fetch.mock.calls[0] as unknown as [string, RequestInit];
    expect(path).toBe("/api/packets/pk-1/findings/A-01%3Apresence%231/dismiss");
    expect(init.method).toBe("POST");
    expect(JSON.parse(init.body as string)).toEqual({ reason: "on file", findingIds: ["A-01:presence#1", "A-02:presence#1"] });
  });
});

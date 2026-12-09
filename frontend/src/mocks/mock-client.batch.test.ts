import { afterEach, describe, expect, it, vi } from "vitest";

// The mock answers a merged row's dismissal like the server: all or none, one audit row, one change per request.
async function client() {
  vi.stubGlobal("window", { location: { search: "?as=staff" } });
  vi.resetModules();
  const { MockApiClient } = await import("./mock-client");
  return new MockApiClient();
}

afterEach(() => vi.unstubAllGlobals());

describe("mock client: dismissing several issues as one", () => {
  it("writes one dismissal and withdraws the request once", async () => {
    const api = await client();
    const before = (await api.getAudit("pk-1001")).length;
    await api.dismissFindings("pk-1001", ["f-1", "f-2"], "Both are on file");
    const added = (await api.getAudit("pk-1001")).slice(before);
    expect(added.map((e) => e.eventType)).toEqual(["FINDING_DISMISSED", "APPROVAL_WITHDRAWN"]);
    expect(added[0]!.payload).toEqual({ findingId: "f-1", findingIds: ["f-1", "f-2"], reason: "Both are on file" });
    expect(added[1]!.payload).toMatchObject({ actionId: "a-501", removedFindingIds: ["f-1", "f-2"] });
    expect((await api.listApprovals()).map((a) => a.actionId)).not.toContain("a-501");
    const p = await api.getPacket("pk-1001");
    expect(p.findings.filter((f) => f.dismissedBy).map((f) => f.findingId)).toEqual(expect.arrayContaining(["f-1", "f-2"]));
  });

  it("marks nothing when one of them is unknown or already dismissed", async () => {
    const api = await client();
    await expect(api.dismissFindings("pk-1001", ["f-1", "nope"], "x")).rejects.toMatchObject({ status: 404 });
    expect((await api.getPacket("pk-1001")).findings.find((f) => f.findingId === "f-1")!.dismissedBy).toBeFalsy();
    await api.dismissFinding("pk-1001", "f-2", "on file");
    await expect(api.dismissFindings("pk-1001", ["f-1", "f-2"], "x")).rejects.toMatchObject({ status: 409 });
    expect((await api.getPacket("pk-1001")).findings.find((f) => f.findingId === "f-1")!.dismissedBy).toBeFalsy();
  });
});

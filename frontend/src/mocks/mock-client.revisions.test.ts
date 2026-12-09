import { afterEach, describe, expect, it, vi } from "vitest";

// The mock answers a dismissal like the server (RequestRevisions): waiting requests are revised or withdrawn.
async function client() {
  vi.stubGlobal("window", { location: { search: "?as=staff" } });
  vi.resetModules();
  const { MockApiClient } = await import("./mock-client");
  return new MockApiClient();
}

afterEach(() => vi.unstubAllGlobals());

describe("mock client: dismissing an issue of a waiting document request", () => {
  it("revises the request to the remaining issue", async () => {
    const api = await client();
    const before = (await api.listApprovals()).find((a) => a.actionId === "a-501")!;
    expect(before.findingIds).toEqual(["f-1", "f-2"]);
    await api.dismissFinding("pk-1001", "f-2", "It is signed on the back");
    const after = (await api.listApprovals()).find((a) => a.actionId === "a-501")!;
    expect(after.findingIds).toEqual(["f-1"]);
    expect(after.findingLabels?.map((l) => l.findingId)).toEqual(["f-1"]);
    expect(after.body).toContain("1. A physical exam");
    expect(after.body).not.toContain("photo consent");
  });

  it("withdraws the request once every issue is dismissed, and refuses a decision on it", async () => {
    const api = await client();
    await api.dismissFinding("pk-1001", "f-1", "Exam is current");
    await api.dismissFinding("pk-1001", "f-2", "Signed on the back");
    expect((await api.listApprovals()).map((a) => a.actionId)).not.toContain("a-501");
    expect((await api.getPacket("pk-1001")).actions.map((a) => a.actionId)).not.toContain("a-501");
    const err = await api.decide("a-501", { decision: "APPROVE" }).catch((e: unknown) => e);
    const { ApiError } = await import("@/api/http-client");
    expect(err).toBeInstanceOf(ApiError);
    expect((err as InstanceType<typeof ApiError>).status).toBe(409);
    expect((err as Error).message).toBe("This document request was withdrawn. Nothing will be saved to the outbox.");
  });

  it("leaves a decided request as it is", async () => {
    const api = await client();
    const decided = (await api.listApprovals()).find((a) => a.actionId === "a-497")!;
    await api.dismissFinding("pk-1001", "f-4", "Not needed");
    expect((await api.listApprovals()).find((a) => a.actionId === "a-497")).toEqual(decided);
  });
});

describe("mock client: withoutListLine", () => {
  it("drops one numbered line and numbers the rest again", async () => {
    const { withoutListLine } = await client().then(() => import("./mock-client"));
    expect(withoutListLine("Hi\n1. a\n2. b\n3. c\nBye", 0, 3)).toBe("Hi\n1. b\n2. c\nBye");
    expect(withoutListLine("Hi\n- a\n- b", 1, 2)).toBe("Hi\n- a");
    expect(withoutListLine("No list here", 0, 2)).toBe("No list here");
  });
});

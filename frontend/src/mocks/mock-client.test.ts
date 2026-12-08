import { afterEach, describe, expect, it, vi } from "vitest";

// The mock answers an escalated decision like the server (DECISIONS M3 line A, plan Q2).
async function clientAs(as: string) {
  vi.stubGlobal("window", { location: { search: `?as=${as}` } });
  vi.resetModules();
  const { MockApiClient } = await import("./mock-client");
  return new MockApiClient();
}

afterEach(() => vi.unstubAllGlobals());

describe("mock client: escalated document requests", () => {
  it("lets an Org admin approve an escalated request", async () => {
    const api = await clientAs("org-admin");
    const escalated = (await api.listApprovals()).find((a) => a.status === "ESCALATED")!;
    const decided = await api.decide(escalated.actionId, { decision: "APPROVE" });
    expect(decided.status).toBe("EXECUTED");
  });

  it("answers 403 to Staff with the server's message", async () => {
    const api = await clientAs("staff");
    const escalated = (await api.listApprovals()).find((a) => a.status === "ESCALATED")!;
    const err = await api.decide(escalated.actionId, { decision: "REJECT", reason: "no" }).catch((e: unknown) => e);
    const { ApiError } = await import("@/api/http-client");
    expect(err).toBeInstanceOf(ApiError);
    expect((err as InstanceType<typeof ApiError>).status).toBe(403);
    expect((err as Error).message).toBe("This document request was escalated. Only an Org admin can decide it now.");
  });
});

import { describe, expect, it } from "vitest";
import { ApiError } from "@/api/http-client";
import { decisionFailed } from "./ApprovalsPage";

// A failed decision shows the server's own message (DECISIONS "Approval races and request origins").
describe("a decision that fails", () => {
  it("409: shows that someone already decided, and reloads the list", () => {
    expect(decisionFailed(new ApiError(409, "Someone already decided on this document request."))).toEqual({
      toast: { tone: "danger", title: "Someone already decided on this document request." },
      reload: true,
    });
  });

  it("403: shows that only an Org admin can decide, and reloads the list", () => {
    const r = decisionFailed(new ApiError(403, "This document request was escalated. Only an Org admin can decide it now."));
    expect(r.toast.title).toBe("This document request was escalated. Only an Org admin can decide it now.");
    expect(r.reload).toBe(true);
  });

  it("503 with an unknown outcome: says to refresh, not that nothing changed", () => {
    expect(decisionFailed(new ApiError(503, "We couldn't confirm your decision. Refresh to see whether it was saved."))).toEqual({
      toast: { tone: "danger", title: "We couldn't confirm your decision. Refresh to see whether it was saved." },
      reload: false,
    });
  });

  it("503 rolled back: shows that nothing changed", () => {
    expect(decisionFailed(new ApiError(503, "We couldn't save your decision. Nothing changed.")).toast.title).toBe(
      "We couldn't save your decision. Nothing changed.",
    );
  });

  it("server not reached: keeps the generic copy", () => {
    const generic = { toast: { tone: "danger", title: "We couldn't save your decision.", body: "Nothing changed. Try again in a minute." }, reload: false };
    expect(decisionFailed(new ApiError(0, "We couldn't reach EnrollCheck. Check that it is running, then try again."))).toEqual(generic);
    expect(decisionFailed(new TypeError("Failed to fetch"))).toEqual(generic);
  });
});

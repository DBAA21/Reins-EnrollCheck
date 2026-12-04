import type { ApiClient } from "@/api/client";
import type { Action, AuditEvent, CurrentUser, Packet, ReviewPhase } from "@/api/types";
import { ApiError } from "@/api/http-client";
import * as fixtures from "./fixtures/data";

/** In-memory stand-in for the enrollcheck-web REST API. Synthetic data only; nothing leaves the browser. */
const PHASES: ReviewPhase[] = ["READING", "LOOKING_UP", "CHECKING", "DOUBLE_CHECKING", "PREPARING", "DONE"];
const STEP_MS = 1200;

const clone = <T,>(v: T): T => structuredClone(v);
const wait = (ms = 150) => new Promise((r) => setTimeout(r, ms));

export class MockApiClient implements ApiClient {
  readonly demo = true;
  private packets = clone(fixtures.packets);
  private actions = clone(fixtures.actions);
  private audit = clone(fixtures.audit);
  private counter = 2000;

  /**
   * The signed-in mock person: `?as=staff|org-admin|platform-admin` picks one and sticks for the tab;
   * `?as=signed-out` starts at the sign-in page, where any email and password sign in as Staff.
   */
  private picked = pickUser();
  private user: CurrentUser = this.picked ?? fixtures.users[0]!;
  private signedIn = this.picked !== null;

  async currentUser() {
    if (!this.signedIn) throw new ApiError(401, "Sign in to continue.");
    return clone(this.user);
  }

  async signIn(_email: string, password: string) {
    await wait(300);
    if (password === "wrong") throw new ApiError(401, "That email and password don't match an account.");
    this.signedIn = true;
    return this.currentUser();
  }

  async signOut() {
    this.signedIn = false;
  }

  onSignedOut() {
    return () => {};
  }

  async listPlugins() {
    await wait();
    return clone(fixtures.plugins);
  }

  async listPackets() {
    await wait();
    return this.packets
      .map(({ packetId, pluginId, applicantName, status, needsApplicant, needsStaff, createdAt }) => ({
        packetId, pluginId, applicantName, status, needsApplicant, needsStaff, createdAt,
      }))
      .sort((a, b) => b.createdAt.localeCompare(a.createdAt));
  }

  async createPacket(input: Parameters<ApiClient["createPacket"]>[0]) {
    await wait(300);
    const packetId = `pk-${++this.counter}`;
    const template = this.packets.find((p) => p.pluginId === input.pluginId && p.findings.length > 0) ?? this.packets[0]!;
    const plugin = fixtures.plugins.find((p) => p.id === input.pluginId)!;
    const nameField = plugin.applicantFields[0]!;
    const packet: Packet = {
      ...clone(template),
      packetId,
      sessionId: `s-${packetId}`,
      applicantName: input.applicant[nameField.id] || "New applicant",
      status: "REVIEWING",
      phase: "READING",
      createdAt: new Date().toISOString(),
      reviewStartedAt: new Date().toISOString(),
      applicant: plugin.applicantFields.map((f) => ({
        fieldId: f.id, label: f.label, value: input.applicant[f.id] ?? "", sensitive: f.sensitive,
      })),
      documents: input.files.map((file, i) => ({
        documentId: `d${i + 1}`,
        typeId: input.documentTypes[file.name] ?? "",
        label: plugin.documentTypes.find((t) => t.id === input.documentTypes[file.name])?.label ?? file.name,
        fileName: file.name,
        pages: 1,
      })),
      actions: [],
    };
    this.packets.push(packet);
    this.audit[packetId] = [];
    return { packetId };
  }

  async getPacket(packetId: string) {
    await wait();
    const p = this.packets.find((x) => x.packetId === packetId);
    if (!p) throw new Error("not-found");
    return { ...clone(p), actions: clone(this.actions.filter((a) => a.packetId === packetId)) };
  }

  watchReview(packetId: string, onPhase: (phase: ReviewPhase) => void) {
    const p = this.packets.find((x) => x.packetId === packetId);
    if (!p || p.phase === "DONE" || p.phase === "FAILED") {
      if (p) onPhase(p.phase);
      return () => {};
    }
    let i = Math.max(0, PHASES.indexOf(p.phase));
    onPhase(PHASES[i]!);
    const timer = setInterval(() => {
      i += 1;
      const phase = PHASES[i]!;
      p.phase = phase;
      if (phase === "DONE") {
        p.status = "NEEDS_APPROVAL";
        clearInterval(timer);
      }
      onPhase(phase);
    }, STEP_MS);
    return () => clearInterval(timer);
  }

  async rerun(packetId: string) {
    await wait();
    const p = this.packets.find((x) => x.packetId === packetId);
    if (p) {
      p.status = "REVIEWING";
      p.phase = "READING";
      p.error = undefined;
      p.reviewStartedAt = new Date().toISOString();
    }
    return { packetId };
  }

  async getPassage(_pluginId: string, chunkId: string) {
    await wait();
    const passage = fixtures.passages[chunkId];
    if (!passage) throw new Error("not-found");
    return clone(passage);
  }

  async markReviewed(packetId: string, findingId: string, note: string) {
    await wait();
    const f = this.packets.find((p) => p.packetId === packetId)?.findings.find((x) => x.findingId === findingId);
    if (f) f.reviewedBy = this.user.name;
    this.log(packetId, "FINDING_REVIEWED", `Marked issue ${findingId} as reviewed${note ? `: ${note}` : ""}`, { findingId, note });
  }

  async getAudit(packetId: string) {
    await wait();
    return clone(this.audit[packetId] ?? []);
  }

  auditDownloadUrl(packetId: string) {
    const lines = (this.audit[packetId] ?? []).map((e) => JSON.stringify(e)).join("\n");
    return URL.createObjectURL(new Blob([lines], { type: "application/x-ndjson" }));
  }

  async logReveal(packetId: string, field: string, label: string) {
    this.log(packetId, "VALUE_REVEALED", `Showed ${label}`, { field });
  }

  async listApprovals() {
    await wait();
    return clone(this.actions).sort((a, b) => b.createdAt.localeCompare(a.createdAt));
  }

  async decide(actionId: string, d: Parameters<ApiClient["decide"]>[1]) {
    await wait(400);
    const a = this.actions.find((x) => x.actionId === actionId);
    if (!a) throw new Error("not-found");
    if (a.status !== "PENDING_APPROVAL") throw new Error("not-pending");
    a.decidedBy = this.user.name;
    a.decidedAt = new Date().toISOString();
    if (d.decision === "REJECT") {
      a.status = "REJECTED";
      a.reason = d.reason;
    } else {
      a.status = "EXECUTED";
      a.outboxFile = `outbox/${a.packetId}-${a.actionId}.txt`;
    }
    this.log(a.packetId, "APPROVAL_DECIDED",
      d.decision === "REJECT" ? `Rejected document request ${actionId}: ${d.reason}` : `Approved document request ${actionId}`,
      { actionId, decision: d.decision, reason: d.reason });
    return clone(a) as Action;
  }

  private log(packetId: string, eventType: AuditEvent["eventType"], summary: string, payload: unknown) {
    const list = (this.audit[packetId] ??= []);
    list.push({
      seq: (list.at(-1)?.seq ?? 0) + 1,
      timestamp: new Date().toISOString(),
      actor: "WebApprover",
      eventType,
      summary,
      user: this.user.name,
      payload,
    });
  }
}

const AS: Record<string, CurrentUser["role"]> = { staff: "STAFF", "org-admin": "ORG_ADMIN", "platform-admin": "PLATFORM_ADMIN" };

function pickUser(): CurrentUser | null {
  let as = new URLSearchParams(window.location.search).get("as");
  try {
    if (as) sessionStorage.setItem("mock-as", as);
    else as = sessionStorage.getItem("mock-as");
  } catch {
    // Storage can be blocked; the query parameter still works for this page load.
  }
  if (as === "signed-out") return null;
  const role = AS[as ?? ""] ?? "STAFF";
  return fixtures.users.find((u) => u.role === role)!;
}

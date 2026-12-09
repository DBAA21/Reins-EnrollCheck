import type { ApiClient } from "./client";
import type { Action, AdminPlugin, AdminUser, AuditEvent, ConnectionInput, ConnectionTest, CurrentUser, DocumentPages, KnowledgeDoc, ModelConnection, ModelConnections, ModelRole, OrgPassage, OrgSettings, RequirementChange, RequirementGroup, NewOrganization, NewUser, Organization, OrganizationDeletion, OrganizationUsage, PlatformPlugin, UserChange, Decision, NewPacket, Packet, PacketSummary, Passage, Plugin, ReviewPhase, SensitiveKind } from "./types";

/** A failed request. `message` is the server's plain sentence (its `{message, problems}` body), safe to show. */
export class ApiError extends Error {
  constructor(readonly status: number, message: string, readonly problems: string[] = [message]) {
    super(message);
  }
}

const FINAL: ReviewPhase[] = ["DONE", "FAILED"];
const LOGIN_PATH = "/api/auth/login";

function csrfToken(): string | null {
  const m = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]*)/);
  return m ? decodeURIComponent(m[1]!) : null;
}

const enc = encodeURIComponent;

/**
 * The enrollcheck-web REST API (SPEC section 4) on the same origin. In development, Vite proxies /api to the web
 * app (vite.config.ts). The session cookie is SameSite=Strict and HttpOnly, so the browser sends it; nothing here
 * stores credentials.
 */
export class HttpApiClient implements ApiClient {
  private signedOut = new Set<() => void>();

  private async request<T>(method: string, path: string, body?: unknown): Promise<T> {
    const headers: Record<string, string> = { Accept: "application/json" };
    // NFR-13: Spring's cookie-to-header CSRF token, echoed on every write once the server sets the cookie.
    const xsrf = method !== "GET" ? csrfToken() : null;
    if (xsrf) headers["X-XSRF-TOKEN"] = xsrf;
    const init: RequestInit = { method, credentials: "same-origin", headers };
    if (body instanceof FormData) init.body = body;
    else if (body !== undefined) {
      init.body = JSON.stringify(body);
      init.headers = { ...init.headers, "Content-Type": "application/json" };
    }
    let res: Response;
    try {
      res = await fetch(path, init);
    } catch {
      throw new ApiError(0, "We couldn't reach EnrollCheck. Check that it is running, then try again.");
    }
    if (res.status === 401 && path !== LOGIN_PATH) this.signedOut.forEach((cb) => cb());
    if (!res.ok) {
      const err = (await res.json().catch(() => null)) as { message?: string; problems?: string[] } | null;
      throw new ApiError(res.status, err?.message ?? "Something went wrong. Try again.", err?.problems);
    }
    if (res.status === 204) return undefined as T;
    return (await res.json()) as T;
  }

  currentUser() {
    return this.request<CurrentUser>("GET", "/api/me");
  }

  /** AC-01. Needs the v0.3 server (requirements M1); the v0.2 server only has POST /api/login. */
  signIn(email: string, password: string) {
    return this.request<CurrentUser>("POST", LOGIN_PATH, { email, password });
  }

  signOut() {
    return this.request<void>("POST", "/api/auth/logout");
  }

  onSignedOut(cb: () => void) {
    this.signedOut.add(cb);
    return () => void this.signedOut.delete(cb);
  }

  listPlugins() {
    return this.request<Plugin[]>("GET", "/api/plugins");
  }

  listPackets() {
    return this.request<PacketSummary[]>("GET", "/api/packets");
  }

  createPacket(input: NewPacket) {
    const form = new FormData();
    form.append("pluginId", input.pluginId);
    form.append("applicant", JSON.stringify(input.applicant));
    // A file with no chosen type stays untagged (UI-03); the server's Reviewer records one for it.
    form.append("documentTypes", JSON.stringify(Object.fromEntries(Object.entries(input.documentTypes).filter(([, t]) => t))));
    for (const f of input.files) form.append("files", f, f.name);
    return this.request<{ packetId: string }>("POST", "/api/packets", form);
  }

  getPacket(packetId: string) {
    return this.request<Packet>("GET", `/api/packets/${enc(packetId)}`);
  }

  /** Server-sent events, each `event: phase` with `{"phase": ...}`; the stream ends after DONE or FAILED. */
  watchReview(packetId: string, onPhase: (phase: ReviewPhase) => void) {
    const es = new EventSource(`/api/packets/${enc(packetId)}/events`);
    es.addEventListener("phase", (e) => {
      const phase = (JSON.parse((e as MessageEvent<string>).data) as { phase: ReviewPhase }).phase;
      if (FINAL.includes(phase)) es.close();
      onPhase(phase);
    });
    return () => es.close();
  }

  rerun(packetId: string) {
    return this.request<{ packetId: string }>("POST", `/api/packets/${enc(packetId)}/rerun`);
  }

  getPassage(pluginId: string, chunkId: string, requirementId?: string) {
    const q = requirementId ? `?requirementId=${enc(requirementId)}` : "";
    return this.request<Passage>("GET", `/api/plugins/${enc(pluginId)}/passages/${enc(chunkId)}${q}`);
  }

  markReviewed(packetId: string, findingId: string, note: string) {
    return this.request<void>("POST", `/api/packets/${enc(packetId)}/findings/${enc(findingId)}/review`, note ? { reason: note } : {});
  }

  getAudit(packetId: string) {
    return this.request<AuditEvent[]>("GET", `/api/packets/${enc(packetId)}/audit`);
  }

  auditDownloadUrl(packetId: string) {
    return `/api/packets/${enc(packetId)}/audit?format=jsonl`;
  }

  logReveal(packetId: string, field: SensitiveKind, label: string) {
    return this.request<void>("POST", `/api/packets/${enc(packetId)}/reveals`, { field, label });
  }

  listApprovals() {
    return this.request<Action[]>("GET", "/api/approvals");
  }

  decide(actionId: string, d: Decision) {
    return this.request<Action>("POST", `/api/approvals/${enc(actionId)}`, d);
  }

  async listOutbox() {
    const list = await this.request<Action[]>("GET", "/api/outbox");
    return list.sort((a, b) => (b.decidedAt ?? b.createdAt).localeCompare(a.decidedAt ?? a.createdAt));
  }

  dismissFinding(packetId: string, findingId: string, reason: string) {
    return this.request<void>("POST", `/api/packets/${enc(packetId)}/findings/${enc(findingId)}/dismiss`, { reason });
  }

  dismissFindings(packetId: string, findingIds: string[], reason: string) {
    const lead = findingIds[0] ?? "";
    return this.request<void>("POST", `/api/packets/${enc(packetId)}/findings/${enc(lead)}/dismiss`, { reason, findingIds });
  }

  listUsers() {
    return this.request<AdminUser[]>("GET", "/api/admin/users");
  }

  createUser(user: NewUser) {
    return this.request<AdminUser>("POST", "/api/admin/users", user);
  }

  updateUser(userId: string, change: UserChange) {
    return this.request<AdminUser>("POST", `/api/admin/users/${enc(userId)}`, change);
  }

  listAdminPlugins() {
    return this.request<AdminPlugin[]>("GET", "/api/admin/plugins");
  }

  setPluginEnabled(pluginId: string, enabled: boolean) {
    return this.request<AdminPlugin>("PUT", `/api/admin/plugins/${enc(pluginId)}`, { enabled });
  }

  listKnowledge() {
    return this.request<KnowledgeDoc[]>("GET", "/api/admin/knowledge");
  }

  uploadKnowledge(pluginId: string, files: File[]) {
    const form = new FormData();
    form.append("pluginId", pluginId);
    for (const f of files) form.append("files", f, f.name);
    return this.request<KnowledgeDoc[]>("POST", "/api/admin/knowledge", form);
  }

  removeKnowledge(documentId: string) {
    return this.request<void>("DELETE", `/api/admin/knowledge/${enc(documentId)}`);
  }

  listOrganizations() {
    return this.request<Organization[]>("GET", "/api/platform/organizations");
  }

  createOrganization(org: NewOrganization) {
    return this.request<Organization>("POST", "/api/platform/organizations", org);
  }

  listPlatformPlugins() {
    return this.request<PlatformPlugin[]>("GET", "/api/platform/plugins");
  }

  listPlatformUsage(month: string) {
    return this.request<OrganizationUsage[]>("GET", `/api/platform/usage?month=${encodeURIComponent(month)}`);
  }

  deleteOrganization(organizationName: string) {
    return this.request<OrganizationDeletion>("POST", "/api/platform/organizations/delete", { organizationName });
  }

  listDeletions() {
    return this.request<OrganizationDeletion[]>("GET", "/api/platform/organizations/deletions");
  }

  getDeletion(jobId: string) {
    return this.request<OrganizationDeletion>("GET", `/api/platform/organizations/deletions/${encodeURIComponent(jobId)}`);
  }

  retryDeletion(jobId: string) {
    return this.request<OrganizationDeletion>("POST", `/api/platform/organizations/deletions/${encodeURIComponent(jobId)}/retry`);
  }

  getDocumentPages(packetId: string, documentId: string) {
    return this.request<DocumentPages>("GET", `/api/packets/${enc(packetId)}/documents/${enc(documentId)}/pages`);
  }

  documentDownloadUrl(packetId: string, documentId: string) {
    return `/api/packets/${enc(packetId)}/documents/${enc(documentId)}`;
  }

  listRequirements() {
    return this.request<RequirementGroup[]>("GET", "/api/admin/requirements");
  }

  changeRequirement(change: RequirementChange) {
    return this.request<{ overrideId: string }>("POST", "/api/admin/requirements", change);
  }

  removeRequirementChange(overrideId: string) {
    return this.request<void>("DELETE", `/api/admin/requirements/${enc(overrideId)}`);
  }

  listPolicyPassages(pluginId: string) {
    return this.request<OrgPassage[]>("GET", `/api/admin/knowledge/passages?pluginId=${enc(pluginId)}`);
  }

  getSettings() {
    return this.request<OrgSettings>("GET", "/api/admin/settings");
  }

  saveSettings(settings: OrgSettings) {
    return this.request<OrgSettings>("PUT", "/api/admin/settings", settings);
  }

  getModelConnections() {
    return this.request<ModelConnections>("GET", "/api/admin/model-connections");
  }

  testModelConnection(role: ModelRole, input: ConnectionInput) {
    return this.request<ConnectionTest>("POST", "/api/admin/model-connections/test", { role, ...input });
  }

  saveModelConnection(role: ModelRole, input: ConnectionInput) {
    return this.request<ModelConnection>("PUT", `/api/admin/model-connections/${enc(role)}`, input);
  }

  removeModelConnection(role: ModelRole) {
    return this.request<void>("DELETE", `/api/admin/model-connections/${enc(role)}`);
  }
}

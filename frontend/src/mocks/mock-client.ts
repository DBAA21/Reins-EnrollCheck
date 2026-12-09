import type { ApiClient } from "@/api/client";
import type { Action, AdminUser, AuditEvent, ConnectionInput, CurrentUser, DocumentPages, KnowledgeDoc, ModelConnection, ModelRole, OrgSettings, RequirementChange, NewOrganization, NewUser, Organization, OrganizationDeletion, Packet, ReviewPhase, UserChange } from "@/api/types";
import { ApiError } from "@/api/http-client";
import * as fixtures from "./fixtures/data";
import { samplePdf } from "./sample-pdf";

/** In-memory stand-in for the enrollcheck-web REST API. Synthetic data only; nothing leaves the browser. */
const PHASES: ReviewPhase[] = ["READING", "LOOKING_UP", "CHECKING", "DOUBLE_CHECKING", "PREPARING", "DONE"];
const STEP_MS = 1200;
const DELETE_STEP_MS = 1500;

const clone = <T,>(v: T): T => structuredClone(v);
const wait = (ms = 150) => new Promise((r) => setTimeout(r, ms));

/** The end of mock indexing: a file name with "scan" fails, anything else is ready. */
function finishIndexing(d: KnowledgeDoc) {
  if (/scan/i.test(d.fileName)) {
    d.status = "FAILED";
    d.error = "This PDF has no text layer. Upload a text-based PDF, a TXT or an MD file.";
  } else {
    d.status = "READY";
    d.passageCount = Math.max(1, Math.round(d.sizeBytes / 4000));
  }
}

/** Bump when the fixtures or the saved shape change, so old demo state in a browser is dropped. */
const STATE_KEY = "enrollcheck-demo-state";
const STATE_VERSION = 2;
type SavedState = {
  version: number; packets: Packet[]; actions: Action[]; audit: Record<string, AuditEvent[]>; users: AdminUser[];
  enabled: string[]; knowledge: KnowledgeDoc[]; orgs: Organization[]; requirements: typeof fixtures.requirementGroups;
  settings: OrgSettings; models: typeof fixtures.modelConnections; deletions: OrganizationDeletion[]; counter: number;
};

export class MockApiClient implements ApiClient {
  readonly demo = true;
  private packets = clone(fixtures.packets);
  private actions = clone(fixtures.actions);
  /** Document requests withdrawn after a dismissal: audit log only (DESIGN.md pattern d). */
  private withdrawn = new Set<string>();
  private audit = clone(fixtures.audit);
  private users = clone(fixtures.adminUsers);
  private enabled = new Set(fixtures.enabledPlugins);
  private knowledge = clone(fixtures.knowledge);
  private orgs = clone(fixtures.organizations);
  private requirements = clone(fixtures.requirementGroups);
  private settings = clone(fixtures.settings);
  private models = clone(fixtures.modelConnections);
  private deletions: OrganizationDeletion[] = [];
  private counter = 2000;
  /** Files uploaded in this tab, so "Download original" returns the file the person chose. */
  private uploads = new Map<string, File>();

  /**
   * The signed-in mock person: `?as=staff|org-admin|platform-admin` picks one and sticks for the tab;
   * `?as=signed-out` starts at the sign-in page, where any email and password sign in as Staff.
   */
  private picked = pickUser();
  private user: CurrentUser = this.picked ?? fixtures.users[0]!;
  private signedIn = this.picked !== null;

  /**
   * Demo changes survive a reload and reach other tabs, like a server would: every call first reads the
   * state another tab may have saved to localStorage, and saves right after it changes anything.
   * `?demo=reset` starts again from the fixtures. Uploaded files stay in memory only, so after a reload
   * their download is a sample PDF.
   */
  private lastSaved: string | null = null;

  constructor() {
    if (typeof window === "undefined" || typeof window.addEventListener !== "function") return;
    try {
      const url = new URL(window.location.href);
      if (url.searchParams.get("demo") === "reset") {
        localStorage.removeItem(STATE_KEY);
        // Drop the flag, so a later reload keeps the demo changes.
        url.searchParams.delete("demo");
        window.history.replaceState(window.history.state, "", url);
      }
    } catch { /* no storage */ }
    this.pull();
    window.addEventListener("storage", (e) => e.key === STATE_KEY && this.pull());
    // Methods run on the unwrapped object, so their own `this.x()` calls aren't synced twice.
    return new Proxy(this, {
      get: (target, key, receiver) => {
        const v = Reflect.get(target, key, receiver);
        if (typeof v !== "function" || key === "constructor") return v;
        return (...args: unknown[]) => {
          target.pull();
          const result = Reflect.apply(v, target, args);
          if (result instanceof Promise) return result.finally(() => target.save());
          target.save();
          return result;
        };
      },
    });
  }

  private snapshot(): string {
    const state: SavedState = {
      version: STATE_VERSION, packets: this.packets, actions: this.actions, audit: this.audit, users: this.users,
      enabled: [...this.enabled], knowledge: this.knowledge, orgs: this.orgs, requirements: this.requirements,
      settings: this.settings, models: this.models, deletions: this.deletions, counter: this.counter,
    };
    return JSON.stringify(state);
  }

  private save() {
    try {
      const raw = this.snapshot();
      if (raw === this.lastSaved) return;
      localStorage.setItem(STATE_KEY, raw);
      this.lastSaved = raw;
    } catch { /* storage blocked or full: the demo still works, it just forgets on reload */ }
  }

  /** Takes the saved state when it is newer than what this tab last saw. */
  private pull() {
    try {
      const raw = localStorage.getItem(STATE_KEY);
      if (!raw || raw === this.lastSaved) return;
      const state = JSON.parse(raw) as SavedState;
      if (state.version !== STATE_VERSION) return;
      Object.assign(this, { ...state, enabled: new Set(state.enabled) });
      this.lastSaved = raw;
      // Indexing timers don't survive a reload: settle what was still running.
      for (const d of this.knowledge) {
        if (d.status === "QUEUED" || d.status === "INDEXING") finishIndexing(d);
      }
    } catch { /* no storage (tests, private mode) or a bad entry: keep what this tab has */ }
  }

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
    return clone(fixtures.plugins.filter((p) => this.enabled.has(p.id)));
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
    input.files.forEach((file, i) => this.uploads.set(`${packetId}/d${i + 1}`, file));
    this.packets.push(packet);
    this.audit[packetId] = [];
    return { packetId };
  }

  async getPacket(packetId: string) {
    await wait();
    const p = this.packets.find((x) => x.packetId === packetId);
    if (!p) throw new Error("not-found");
    return { ...clone(p), actions: clone(this.actions.filter((a) => a.packetId === packetId && !this.withdrawn.has(a.actionId))) };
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
      this.pull();
      const q = this.packets.find((x) => x.packetId === packetId);
      if (!q) return clearInterval(timer);
      i = Math.max(i, PHASES.indexOf(q.phase)) + 1;
      const phase = PHASES[Math.min(i, PHASES.length - 1)]!;
      q.phase = phase;
      if (phase === "DONE") {
        q.status = "NEEDS_APPROVAL";
        clearInterval(timer);
      }
      this.save();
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

  async listOutbox() {
    await wait();
    return clone(this.actions.filter((a) => a.status === "EXECUTED"))
      .sort((a, b) => (b.decidedAt ?? b.createdAt).localeCompare(a.decidedAt ?? a.createdAt));
  }

  async dismissFinding(packetId: string, findingId: string, reason: string) {
    await this.dismissFindings(packetId, [findingId], reason);
  }

  /** Like the server: every issue is checked before any is marked, then one audit row and one revision pass. */
  async dismissFindings(packetId: string, findingIds: string[], reason: string) {
    await wait();
    if (!reason.trim()) throw new ApiError(400, "Say why this issue is wrong.");
    const all = this.packets.find((p) => p.packetId === packetId)?.findings ?? [];
    if (findingIds.length === 0 || findingIds.length > all.length + 1 || findingIds.some((id) => !id?.trim()))
      throw new ApiError(400, "Name each issue to dismiss, and only issues of this packet.");
    const ids = [...new Set(findingIds)];
    const unknown = ids.find((id) => !all.some((x) => x.findingId === id));
    if (unknown) throw new ApiError(404, `Packet ${packetId} has no issue ${unknown}.`);
    const found = ids.map((id) => all.find((x) => x.findingId === id));
    if (found.some((f) => f!.dismissedBy)) throw new ApiError(409, "This issue was already dismissed.");
    for (const f of found) {
      f!.dismissedBy = this.user.name;
      f!.dismissReason = reason;
    }
    this.log(packetId, "FINDING_DISMISSED", `Dismissed ${ids.length === 1 ? "issue" : "issues"} ${ids.join(", ")}: ${reason}`,
      { findingId: ids[0], findingIds: ids, reason });
    this.reviseRequests(packetId, ids);
  }

  /**
   * Like the server (RequestRevisions): a document request still waiting for a decision that asks about the dismissed
   * issue then asks only about the rest, its draft without that issue's line; with nothing left it is withdrawn, which
   * leaves it out of every list. A decided request never changes.
   */
  private reviseRequests(packetId: string, dismissed: string[]) {
    for (const a of this.actions) {
      const removed = a.findingIds.filter((id) => dismissed.includes(id));
      if (a.packetId !== packetId || this.withdrawn.has(a.actionId) || removed.length === 0) continue;
      if (a.status !== "PENDING_APPROVAL" && a.status !== "ESCALATED") continue;
      const left = a.findingIds.filter((id) => !dismissed.includes(id));
      if (left.length === 0) {
        this.withdrawn.add(a.actionId);
        this.log(packetId, "APPROVAL_WITHDRAWN",
          "Document request withdrawn: every issue it asked about was dismissed. Nothing was saved to the outbox",
          { actionId: a.actionId, removedFindingIds: removed });
        continue;
      }
      // One line at a time, last first, so each index still points at its line.
      for (const id of [...removed].reverse()) {
        const ids = a.findingIds;
        a.body = withoutListLine(a.body, ids.indexOf(id), ids.length);
        a.findingIds = ids.filter((x) => x !== id);
      }
      a.findingLabels = a.findingLabels?.filter((l) => left.includes(l.findingId));
      this.log(packetId, "APPROVAL_REVISED",
        `Document request updated: it no longer asks about ${removed.length === 1 ? "issue" : "issues"} ${removed.join(", ")}`,
        { actionId: a.actionId, findingIds: left, removedFindingIds: removed });
    }
  }

  async listUsers() {
    await wait();
    this.adminOnly();
    return clone(this.users);
  }

  async createUser(u: NewUser) {
    await wait(300);
    this.adminOnly();
    const problems: string[] = [];
    if (!u.name.trim()) problems.push("Enter a name.");
    if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(u.email)) problems.push("Enter an email address like name@example.org.");
    if (u.password.length < 12) problems.push("Use at least 12 characters for the password.");
    if (problems.length) throw new ApiError(400, problems[0]!, problems);
    if (this.users.some((x) => x.email.toLowerCase() === u.email.toLowerCase()))
      throw new ApiError(409, "Someone in your organization already uses this email.");
    const user: AdminUser = { userId: `u-${++this.counter}`, name: u.name.trim(), email: u.email.trim(), role: u.role, active: true, lastSignInAt: null };
    this.users.push(user);
    return clone(user);
  }

  async updateUser(userId: string, change: UserChange) {
    await wait(300);
    this.adminOnly();
    const u = this.users.find((x) => x.userId === userId);
    if (!u) throw new ApiError(404, "This user doesn't exist.");
    const demotes = change.role === "STAFF" || change.active === false;
    if (demotes && userId === this.user.userId) throw new ApiError(409, "You can't disable or demote your own account.");
    if (demotes && u.role === "ORG_ADMIN" && this.users.filter((x) => x.role === "ORG_ADMIN" && x.active).length <= 1)
      throw new ApiError(409, "Keep at least one active Org admin.");
    Object.assign(u, change);
    return clone(u);
  }

  async listAdminPlugins() {
    await wait();
    this.adminOnly();
    return fixtures.plugins.map((p) => ({ pluginId: p.id, displayName: p.displayName, enabled: this.enabled.has(p.id) }));
  }

  async setPluginEnabled(pluginId: string, enabled: boolean) {
    await wait(300);
    this.adminOnly();
    const p = fixtures.plugins.find((x) => x.id === pluginId);
    if (!p) throw new ApiError(404, "This checklist isn't installed.");
    if (enabled) this.enabled.add(pluginId);
    else this.enabled.delete(pluginId);
    return { pluginId, displayName: p.displayName, enabled };
  }

  async listKnowledge() {
    await wait();
    this.adminOnly();
    return clone(this.knowledge);
  }

  /** Indexing runs in the background (DR-12): QUEUED, then INDEXING, then READY; a name with "scan" fails. */
  async uploadKnowledge(pluginId: string, files: File[]) {
    await wait(300);
    this.adminOnly();
    const bad = files.filter((f) => !/\.(pdf|txt|md)$/i.test(f.name));
    if (bad.length) throw new ApiError(400, `${bad[0]!.name} can't be used. Use PDF, TXT or MD.`);
    if (!this.enabled.has(pluginId)) throw new ApiError(409, "Turn this checklist on before adding policy documents.");
    const added: KnowledgeDoc[] = files.map((f) => ({
      documentId: `k-${++this.counter}`, pluginId, fileName: f.name, sizeBytes: f.size, uploadedAt: new Date().toISOString(),
      uploadedBy: this.user.name, status: "QUEUED", passageCount: null,
    }));
    this.knowledge.push(...added);
    for (const d of added) {
      const settle = (f: (doc: KnowledgeDoc) => void) => () => {
        this.pull();
        const doc = this.knowledge.find((k) => k.documentId === d.documentId);
        if (doc) f(doc);
        this.save();
      };
      setTimeout(settle((d) => d.status === "QUEUED" && (d.status = "INDEXING")), 1500);
      setTimeout(settle(finishIndexing), 3500);
    }
    return clone(added);
  }

  async removeKnowledge(documentId: string) {
    await wait(300);
    this.adminOnly();
    if (!this.knowledge.some((d) => d.documentId === documentId)) throw new ApiError(404, "This document doesn't exist.");
    this.knowledge = this.knowledge.filter((d) => d.documentId !== documentId);
  }

  async listOrganizations() {
    await wait();
    this.platformOnly();
    this.deletions.forEach((d) => this.advance(d));
    return clone(this.orgs);
  }

  async createOrganization(o: NewOrganization) {
    await wait(300);
    this.platformOnly();
    const problems: string[] = [];
    if (!o.name.trim()) problems.push("Enter the organization's name.");
    if (!o.admin.name.trim()) problems.push("Enter the first Org admin's name.");
    if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(o.admin.email)) problems.push("Enter an email address like name@example.org.");
    if (o.admin.password.length < 12) problems.push("Use at least 12 characters for the password.");
    if (problems.length) throw new ApiError(400, problems[0]!, problems);
    if (this.orgs.some((x) => x.name.toLowerCase() === o.name.trim().toLowerCase()))
      throw new ApiError(409, "An organization with this name already exists.");
    const org: Organization = { orgId: `org-${++this.counter}`, name: o.name.trim(), createdAt: new Date().toISOString(), userCount: 1, enabledPluginIds: [] };
    this.orgs.push(org);
    return clone(org);
  }

  async listPlatformUsage(month: string) {
    await wait();
    this.platformOnly();
    const now = new Date();
    const [y, m] = month.split("-").map(Number);
    const back = (now.getUTCFullYear() - y!) * 12 + (now.getUTCMonth() + 1 - m!);
    return this.orgs.map((o) => ({
      orgId: o.orgId, name: o.name, month,
      ...(fixtures.usage[o.orgId]?.[back] ?? { reviews: 0, llmCalls: 0, inputTokens: 0, outputTokens: 0 }),
    }));
  }

  /** DR-16 in the mock: the job moves one step every DELETE_STEP_MS, worked out from the clock, so a reload keeps it going. */
  async deleteOrganization(organizationName: string) {
    await wait(300);
    this.platformOnly();
    const org = this.orgs.find((o) => o.name === organizationName);
    if (!org) throw new ApiError(400, "Type the organization's name exactly as it is shown.");
    if (this.deletions.some((d) => d.orgId === org.orgId && d.state !== "DONE"))
      throw new ApiError(409, "This organization is already being deleted.");
    const now = new Date().toISOString();
    const job: OrganizationDeletion = {
      jobId: `del-${++this.counter}`, orgId: org.orgId, state: "QUEUED", step: "DRAIN", attempts: 0,
      requestedAt: now, updatedAt: now, finishedAt: null, lastError: null, counts: {},
    };
    this.deletions.push(job);
    return clone(job);
  }

  async listDeletions() {
    await wait();
    this.platformOnly();
    this.deletions.forEach((d) => this.advance(d));
    return clone(this.deletions);
  }

  async getDeletion(jobId: string) {
    await wait();
    this.platformOnly();
    const d = this.deletions.find((x) => x.jobId === jobId);
    if (!d) throw new ApiError(404, "There is no such deletion.");
    this.advance(d);
    return clone(d);
  }

  async retryDeletion(jobId: string) {
    await wait(300);
    this.platformOnly();
    const d = this.deletions.find((x) => x.jobId === jobId);
    if (!d) throw new ApiError(404, "There is no such deletion.");
    if (d.state !== "FAILED") throw new ApiError(409, "Only a failed deletion can be retried.");
    Object.assign(d, { state: "QUEUED", lastError: null, updatedAt: new Date().toISOString() });
    return clone(d);
  }

  private advance(d: OrganizationDeletion) {
    const steps: OrganizationDeletion["step"][] = ["DRAIN", "GRAPH", "FILES", "DATABASE", "VERIFY", "SETTLE", "DONE"];
    while (d.state === "QUEUED" || d.state === "RUNNING") {
      const since = Date.parse(d.updatedAt ?? d.requestedAt);
      if (Date.now() - since < DELETE_STEP_MS) return;
      const at = new Date(since + DELETE_STEP_MS).toISOString();
      if (d.state === "QUEUED") {
        Object.assign(d, { state: "RUNNING", attempts: d.attempts + 1, updatedAt: at });
        continue;
      }
      if (d.step === "FILES" && d.attempts === 1 && fixtures.deletionStopsOnce.includes(d.orgId)) {
        Object.assign(d, { state: "FAILED", lastError: "The organization's files could not be deleted.", updatedAt: at });
        return;
      }
      const next = steps[steps.indexOf(d.step) + 1]!;
      Object.assign(d, { step: next, updatedAt: at });
      if (next === "DONE") {
        const org = this.orgs.find((o) => o.orgId === d.orgId);
        Object.assign(d, {
          state: "DONE", finishedAt: at,
          counts: { users: org?.userCount ?? 0, packets: 14, audit_events: 1_180, policy_documents: 6, graph_nodes: 312, files: 18 },
        });
        this.orgs = this.orgs.filter((o) => o.orgId !== d.orgId);
      }
    }
  }

  async listPlatformPlugins() {
    await wait();
    this.platformOnly();
    return clone(fixtures.platformPlugins);
  }

  async getDocumentPages(packetId: string, documentId: string): Promise<DocumentPages> {
    await wait();
    const p = this.packets.find((x) => x.packetId === packetId);
    const doc = p?.documents.find((d) => d.documentId === documentId);
    if (!p || !doc) throw new ApiError(404, "This document doesn't exist.");
    const texts = this.pageTexts(packetId, documentId, doc.label, doc.pages);
    return {
      documentId, typeId: doc.typeId, label: doc.label, fileName: doc.fileName,
      pages: texts.map((text, i) => {
        const ev = p.findings.flatMap((f) => f.evidence.map((e) => ({ f, e })))
          .filter(({ e }) => e.documentId === documentId && e.page === i + 1 && e.quote && text.includes(e.quote));
        return {
          number: i + 1,
          text,
          highlights: ev.map(({ f, e }) => ({ findingId: f.findingId, start: text.indexOf(e.quote!), end: text.indexOf(e.quote!) + e.quote!.length })),
          sensitive: ev.filter(({ e }) => e.sensitive).map(({ e }) => ({ start: text.indexOf(e.quote!), end: text.indexOf(e.quote!) + e.quote!.length, kind: e.sensitive! })),
        };
      }),
    };
  }

  /** Fixture text when there is some; otherwise a made-up page per page, so the viewer is never empty in demo mode. */
  private pageTexts(packetId: string, documentId: string, label: string, pages: number) {
    return fixtures.documentText[`${packetId}/${documentId}`]
      ?? Array.from({ length: Math.max(pages, 1) }, (_, i) => `${label.toUpperCase()}\n\nSample page ${i + 1} of ${Math.max(pages, 1)}.\nDemo data: this text is made up.`);
  }

  documentDownloadUrl(packetId: string, documentId: string) {
    const upload = this.uploads.get(`${packetId}/${documentId}`);
    if (upload) return URL.createObjectURL(upload);
    const doc = this.packets.find((x) => x.packetId === packetId)?.documents.find((d) => d.documentId === documentId);
    return URL.createObjectURL(samplePdf(this.pageTexts(packetId, documentId, doc?.label ?? "Document", doc?.pages ?? 1)));
  }

  async listRequirements() {
    await wait();
    this.adminOnly();
    return clone(this.requirements.filter((g) => this.enabled.has(g.pluginId)));
  }

  /** KL-05: a change may only make a requirement stricter. */
  async changeRequirement(c: RequirementChange) {
    await wait(300);
    this.adminOnly();
    const group = this.requirements.find((g) => g.pluginId === c.pluginId);
    if (!group) throw new ApiError(404, "This checklist isn't turned on.");
    const overrideId = `o-${++this.counter}`;
    const passage = fixtures.policyPassages.find((x) => x.chunkId === c.policyChunkId);
    if (!passage) throw new ApiError(400, "Choose one of your policy passages.");
    if (c.type === "TIGHTEN") {
      const check = group.requirements.find((r) => r.requirementId === c.requirementId)?.checks[c.checkIndex];
      if (!check?.limit) throw new ApiError(404, "This check has no limit to change.");
      if (!(c.value > 0 && c.value < check.limit.pluginValue))
        throw new ApiError(400, `This would be less strict than the checklist (${check.limit.pluginValue}). Organizations can only tighten requirements.`);
      check.summary = check.summary.replace(String(check.limit.value), String(c.value));
      check.limit = { ...check.limit, value: c.value, overrideId, policyChunkId: c.policyChunkId };
    } else {
      if (!c.description.trim()) throw new ApiError(400, "Describe the requirement.");
      const n = group.requirements.filter((r) => r.origin === "ORG").length + 1;
      const type = fixtures.plugins.find((p) => p.id === c.pluginId)?.documentTypes.find((t) => t.id === c.documentType);
      if (!type) throw new ApiError(400, "Choose a document type.");
      group.requirements.push({
        requirementId: `ORG-${n}`, description: c.description.trim(), documentType: { id: type.id, label: type.label },
        origin: "ORG", overrideId, policyChunkId: c.policyChunkId, checks: [{ kind: "presence", summary: "Must be on file" }],
      });
    }
    return { overrideId };
  }

  async removeRequirementChange(overrideId: string) {
    await wait(300);
    this.adminOnly();
    for (const g of this.requirements) {
      g.requirements = g.requirements.filter((r) => r.overrideId !== overrideId);
      for (const r of g.requirements)
        for (const c of r.checks)
          if (c.limit?.overrideId === overrideId) {
            c.summary = c.summary.replace(String(c.limit.value), String(c.limit.pluginValue));
            c.limit = { value: c.limit.pluginValue, unit: c.limit.unit, pluginValue: c.limit.pluginValue };
          }
    }
  }

  async listPolicyPassages(pluginId: string) {
    await wait();
    this.adminOnly();
    const ready = new Set(this.knowledge.filter((d) => d.pluginId === pluginId && d.status === "READY").map((d) => d.documentId));
    return clone(fixtures.policyPassages.filter((p) => ready.has(p.documentId)));
  }

  async getSettings() {
    await wait();
    this.adminOnly();
    return clone(this.settings);
  }

  async saveSettings(v: OrgSettings) {
    await wait(300);
    this.adminOnly();
    const problems: string[] = [];
    if (!v.organizationName.trim()) problems.push("Enter the organization's name.");
    if (!v.emailSenderName.trim()) problems.push("Enter a sender name.");
    if (v.escalationContact.email && !/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(v.escalationContact.email)) problems.push("Enter an email address like name@example.org.");
    if (problems.length) throw new ApiError(400, problems[0]!, problems);
    this.settings = clone(v);
    return clone(v);
  }

  async getModelConnections() {
    await wait();
    this.adminOnly();
    return clone(this.models);
  }

  /** LM-06 and LM-08 in the mock: a model ID with "notools" can't call tools; http and private hosts are refused. */
  async testModelConnection(_role: ModelRole, c: ConnectionInput) {
    await wait(600);
    this.adminOnly();
    const problems: string[] = [];
    const saved = this.models.roles.find((x) => x.role === _role)?.connection;
    const same = saved && saved.provider === c.provider && (saved.baseUrl ?? "") === (c.baseUrl ?? "");
    if (!c.apiKey && !(saved?.keySet && same))
      throw new ApiError(400, saved?.keySet ? "Enter the API key again: the provider or base URL changed." : "Enter the API key.");
    if (c.provider === "ANTHROPIC" && c.baseUrl)
      throw new ApiError(400, "An Anthropic connection uses Anthropic's own address. Leave the base URL empty.");
    if (c.provider === "OPENAI_COMPATIBLE") {
      if (!c.baseUrl?.startsWith("https://")) problems.push("Use an https:// address.");
      else if (/\/\/(localhost|127\.|10\.|192\.168\.)/.test(c.baseUrl)) problems.push("This address is on a private network. A platform admin has to approve it.");
    }
    if (!c.modelId.trim()) problems.push("Enter the model ID.");
    const toolCalling = !/notools/i.test(c.modelId);
    if (!toolCalling) problems.push("The model didn't answer the tool call. EnrollCheck needs a model with tool calling.");
    return { ok: problems.length === 0, capabilities: { toolCalling, jsonSchemaOutput: toolCalling, samplingParams: c.provider === "OPENAI_COMPATIBLE" }, problems };
  }

  async saveModelConnection(role: ModelRole, c: ConnectionInput) {
    const t = await this.testModelConnection(role, c);
    if (!t.ok) throw new ApiError(400, t.problems[0]!, t.problems);
    const r = this.models.roles.find((x) => x.role === role)!;
    const keySet = Boolean(c.apiKey) || Boolean(r.connection?.keySet);
    const saved: ModelConnection = {
      provider: c.provider, baseUrl: c.provider === "OPENAI_COMPATIBLE" ? c.baseUrl : null, modelId: c.modelId.trim(),
      keySet, capabilities: t.capabilities, testedAt: new Date().toISOString(),
    };
    r.connection = saved;
    return clone(saved);
  }

  async removeModelConnection(role: ModelRole) {
    await wait(300);
    this.adminOnly();
    this.models.roles.find((x) => x.role === role)!.connection = null;
  }

  private platformOnly() {
    if (this.user.role !== "PLATFORM_ADMIN") throw new ApiError(403, "Only a platform admin can do this.");
  }

  /** AC-04: the server answers 403 to anyone but an Org admin. */
  private adminOnly() {
    if (this.user.role !== "ORG_ADMIN") throw new ApiError(403, "Only an Org admin can do this.");
  }

  async listApprovals() {
    await wait();
    return clone(this.actions.filter((a) => !this.withdrawn.has(a.actionId))).sort((a, b) => b.createdAt.localeCompare(a.createdAt));
  }

  async decide(actionId: string, d: Parameters<ApiClient["decide"]>[1]) {
    await wait(400);
    const a = this.actions.find((x) => x.actionId === actionId);
    if (!a) throw new Error("not-found");
    if (this.withdrawn.has(actionId))
      throw new ApiError(409, "This document request was withdrawn. Nothing will be saved to the outbox.");
    // Same answers as the server (ApprovalController): an escalated request is for an Org admin only.
    if (a.status === "ESCALATED" && this.user.role !== "ORG_ADMIN")
      throw new ApiError(403, "This document request was escalated. Only an Org admin can decide it now.");
    if (a.status !== "PENDING_APPROVAL" && a.status !== "ESCALATED") throw new ApiError(409, "Someone already decided on this document request.");
    a.decidedBy = this.user.name;
    a.decidedAt = new Date().toISOString();
    // Like the server: the staff note and the escalation note belong to an undecided request only.
    delete a.staffNote;
    delete a.decisionNote;
    if (d.decision === "REJECT") {
      a.status = "REJECTED";
      a.reason = d.reason;
    } else {
      a.status = "EXECUTED";
      a.outboxFile = `outbox/${a.packetId}-${a.actionId}.txt`;
      if (d.editedDraft) {
        a.body = d.editedDraft;
        a.editedBy = this.user.name;
      }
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

/**
 * The draft without the dismissed issue's line: when the draft lists one line per issue ("1. …" or "- …", in issue
 * order), that line goes and the rest are numbered again. Any other draft is left as it is.
 */
export function withoutListLine(body: string, index: number, count: number): string {
  const lines = body.split("\n");
  const listed = lines.map((l, i) => (/^(\d+\.|-) /.test(l) ? i : -1)).filter((i) => i >= 0);
  if (index < 0 || listed.length !== count) return body;
  const drop = listed[index]!;
  let n = 0;
  return lines
    .filter((_, i) => i !== drop)
    .map((l) => (/^\d+\. /.test(l) ? l.replace(/^\d+\./, `${++n}.`) : l))
    .join("\n");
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

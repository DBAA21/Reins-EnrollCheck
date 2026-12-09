import type {
  Action,
  AdminPlugin,
  AdminUser,
  AuditEvent,
  ConnectionInput,
  ConnectionTest,
  DocumentPages,
  KnowledgeDoc,
  ModelConnection,
  ModelConnections,
  ModelRole,
  OrgPassage,
  OrgSettings,
  RequirementChange,
  RequirementGroup,
  NewOrganization,
  Organization,
  OrganizationDeletion,
  OrganizationUsage,
  PlatformPlugin,
  CurrentUser,
  Decision,
  NewPacket,
  Packet,
  PacketSummary,
  Passage,
  NewUser,
  Plugin,
  ReviewPhase,
  SensitiveKind,
  UserChange,
} from "./types";

/**
 * Everything the pages need from the server. HttpApiClient calls the enrollcheck-web REST API (SPEC section 4);
 * MockApiClient stands in for it with synthetic data. Each method names its endpoint.
 */
export interface ApiClient {
  /** True for the synthetic mock data, so the page can say so. */
  readonly demo?: boolean;
  /** GET /api/me; fails with ApiError status 401 when signed out (UI-13) */
  currentUser(): Promise<CurrentUser>;
  /** POST /api/auth/login with email and password (AC-01) */
  signIn(email: string, password: string): Promise<CurrentUser>;
  /** POST /api/auth/logout */
  signOut(): Promise<void>;
  /** Calls `onSignedOut` whenever a request finds the session gone. Returns an unsubscribe function. */
  onSignedOut(onSignedOut: () => void): () => void;
  /** GET /api/plugins */
  listPlugins(): Promise<Plugin[]>;
  /** GET /api/packets */
  listPackets(): Promise<PacketSummary[]>;
  /** POST /api/packets (multipart: applicant form + files); starts a review */
  createPacket(input: NewPacket): Promise<{ packetId: string }>;
  /** GET /api/packets/{id} */
  getPacket(packetId: string): Promise<Packet>;
  /** GET /api/packets/{id}/events (server-sent events). Returns an unsubscribe function. */
  watchReview(packetId: string, onPhase: (phase: ReviewPhase) => void): () => void;
  /** POST /api/packets/{id}/rerun; FR-26: the re-run is a new packet with its own id */
  rerun(packetId: string): Promise<{ packetId: string }>;
  /** GET /api/plugins/{pluginId}/passages/{chunkId}?requirementId= (not in SPEC v0.2 yet; enrollcheck-web PR #17) */
  getPassage(pluginId: string, chunkId: string, requirementId?: string): Promise<Passage>;
  /** POST /api/packets/{id}/findings/{findingId}/review (FR-28; not in SPEC v0.2 yet) */
  markReviewed(packetId: string, findingId: string, note: string): Promise<void>;
  /** GET /api/packets/{id}/audit */
  getAudit(packetId: string): Promise<AuditEvent[]>;
  /** GET /api/packets/{id}/audit?format=jsonl */
  auditDownloadUrl(packetId: string): string;
  /** POST /api/packets/{id}/reveals (FR-30, Could; not in SPEC v0.2 yet) */
  logReveal(packetId: string, field: SensitiveKind, label: string): Promise<void>;
  /** GET /api/approvals: waiting ones first, then decided ones (SPEC v0.2 lists only waiting actions) */
  listApprovals(): Promise<Action[]>;
  /** POST /api/approvals/{actionId}; the server records the signed-in user */
  decide(actionId: string, decision: Decision): Promise<Action>;
  /** GET /api/outbox: approved document requests saved to the outbox, newest first */
  listOutbox(): Promise<Action[]>;
  /** POST /api/packets/{id}/findings/{findingId}/dismiss (UI-07) */
  dismissFinding(packetId: string, findingId: string, reason: string): Promise<void>;
  /**
   * The same endpoint for a merged issue row: the first id in the path, every id in `findingIds`. One step, all or
   * none, one audit row; a waiting document request changes once.
   */
  dismissFindings(packetId: string, findingIds: string[], reason: string): Promise<void>;

  // Org admin (DESIGN.md pattern l). Staff calls get 403 (AC-04).
  /** GET /api/admin/users */
  listUsers(): Promise<AdminUser[]>;
  /** POST /api/admin/users */
  createUser(user: NewUser): Promise<AdminUser>;
  /** POST /api/admin/users/{userId} */
  updateUser(userId: string, change: UserChange): Promise<AdminUser>;
  /** GET /api/admin/plugins */
  listAdminPlugins(): Promise<AdminPlugin[]>;
  /** PUT /api/admin/plugins/{pluginId} */
  setPluginEnabled(pluginId: string, enabled: boolean): Promise<AdminPlugin>;
  /** GET /api/admin/knowledge */
  listKnowledge(): Promise<KnowledgeDoc[]>;
  /** POST /api/admin/knowledge (multipart: pluginId, files); indexing runs in the background */
  uploadKnowledge(pluginId: string, files: File[]): Promise<KnowledgeDoc[]>;
  /** DELETE /api/admin/knowledge/{documentId} */
  removeKnowledge(documentId: string): Promise<void>;

  // Platform admin (DESIGN.md pattern l "Organizations"). No organization data (TI-07).
  /** GET /api/platform/organizations */
  listOrganizations(): Promise<Organization[]>;
  /** POST /api/platform/organizations: the organization and its first Org admin */
  createOrganization(org: NewOrganization): Promise<Organization>;
  /** GET /api/platform/plugins */
  listPlatformPlugins(): Promise<PlatformPlugin[]>;
  /** GET /api/platform/usage?month=YYYY-MM: every organization's counts for one UTC month (DR-15) */
  listPlatformUsage(month: string): Promise<OrganizationUsage[]>;
  /** POST /api/platform/organizations/delete `{organizationName}`: the exact name confirms it; no orgId (TI-02, DR-16) */
  deleteOrganization(organizationName: string): Promise<OrganizationDeletion>;
  /** GET /api/platform/organizations/deletions */
  listDeletions(): Promise<OrganizationDeletion[]>;
  /** GET /api/platform/organizations/deletions/{jobId} */
  getDeletion(jobId: string): Promise<OrganizationDeletion>;
  /** POST /api/platform/organizations/deletions/{jobId}/retry: a FAILED deletion runs again from its step */
  retryDeletion(jobId: string): Promise<OrganizationDeletion>;

  /** GET /api/packets/{id}/documents/{docId}/pages (DESIGN.md pattern m) */
  getDocumentPages(packetId: string, documentId: string): Promise<DocumentPages>;
  /** GET /api/packets/{id}/documents/{docId}: the original file, as a download (DR-13); logged as a reveal */
  documentDownloadUrl(packetId: string, documentId: string): string;

  // Org admin, F4 (DESIGN.md pattern l).
  /** GET /api/admin/requirements */
  listRequirements(): Promise<RequirementGroup[]>;
  /** POST /api/admin/requirements */
  changeRequirement(change: RequirementChange): Promise<{ overrideId: string }>;
  /** DELETE /api/admin/requirements/{overrideId} */
  removeRequirementChange(overrideId: string): Promise<void>;
  /** GET /api/admin/knowledge/passages?pluginId= */
  listPolicyPassages(pluginId: string): Promise<OrgPassage[]>;
  /** GET /api/admin/settings */
  getSettings(): Promise<OrgSettings>;
  /** PUT /api/admin/settings */
  saveSettings(settings: OrgSettings): Promise<OrgSettings>;
  /** GET /api/admin/model-connections */
  getModelConnections(): Promise<ModelConnections>;
  /** POST /api/admin/model-connections/test (LM-06) */
  testModelConnection(role: ModelRole, input: ConnectionInput): Promise<ConnectionTest>;
  /** PUT /api/admin/model-connections/{role}; the server tests again before saving */
  saveModelConnection(role: ModelRole, input: ConnectionInput): Promise<ModelConnection>;
  /** DELETE /api/admin/model-connections/{role}: back to the platform default */
  removeModelConnection(role: ModelRole): Promise<void>;
}

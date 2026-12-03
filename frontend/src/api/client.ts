import type {
  Action,
  AuditEvent,
  CurrentUser,
  Decision,
  NewPacket,
  Packet,
  PacketSummary,
  Passage,
  Plugin,
  ReviewPhase,
  SensitiveKind,
} from "./types";

/**
 * Everything the pages need from the server. The HTTP implementation will call the enrollcheck-web REST API
 * (SPEC section 4); until it exists, the app runs on MockApiClient. Each method names its endpoint.
 */
export interface ApiClient {
  /** GET /api/me */
  currentUser(): Promise<CurrentUser>;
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
  /** POST /api/packets/{id}/rerun */
  rerun(packetId: string): Promise<void>;
  /** GET /api/plugins/{pluginId}/passages/{chunkId} (not in SPEC v0.2 yet) */
  getPassage(pluginId: string, chunkId: string): Promise<Passage>;
  /** POST /api/packets/{id}/findings/{findingId}/review (FR-28; not in SPEC v0.2 yet) */
  markReviewed(packetId: string, findingId: string, note: string): Promise<void>;
  /** GET /api/packets/{id}/audit */
  getAudit(packetId: string): Promise<AuditEvent[]>;
  /** GET /api/packets/{id}/audit?format=jsonl */
  auditDownloadUrl(packetId: string): string;
  /** POST /api/packets/{id}/reveals (FR-30, Could; not in SPEC v0.2 yet) */
  logReveal(packetId: string, field: SensitiveKind, label: string): Promise<void>;
  /** GET /api/approvals?state=all (SPEC v0.2 lists only waiting actions) */
  listApprovals(): Promise<Action[]>;
  /** POST /api/approvals/{actionId}; the server records the signed-in user */
  decide(actionId: string, decision: Decision): Promise<Action>;
}

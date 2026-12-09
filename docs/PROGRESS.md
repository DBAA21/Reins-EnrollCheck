# Progress

## Milestones
Milestones are defined in docs/requirements.md section 17 (v0.3, adopted 2026-12-03). v0.3 makes EnrollCheck multi-tenant, so all five are open again. What carries over from v0.1/v0.2 is noted per milestone; the tags `m1-done`, `m2-done`, `m3-done` and `m4-baseline` stay as history.
- [x] M1 Skeleton end to end (done 2026-12-06, tag `m1-v03-done`; v0.1's `m1-done` stays as history): enrollcheck-store with Flyway, sign-in with Platform admin / Org admin / Staff, orgId on every table, one seeded organization. Carried over: BOM, plugin-api, testkit, actors, fake LLM, plugin-stub, REST API, frontend with Tailwind tokens
- [ ] M2 daycare-ma: Domains screen; Neo4j packet nodes with orgId. Carried over: plugin, corpus, graph, Reviewer tools, test set, New packet and Packet review screens, configs 1–2 offline
- [ ] M3 Judge, approvals and audit: approvals by a user of the packet's organization, escalation to the Org admin, audit log in an append-only table, Users screen. Carried over: pre-check, Judge loop, ApprovalActor timers, outbox, Approvals, Audit log and Outbox screens
- [x] (after v0.1 M3) report.html slice (D6), kept as a developer artifact
- [ ] M4 onboarding-ma, second organization, isolation: organization knowledge (KL-01..03, KL-06), Knowledge and Organizations screens, the isolation suite (TI-06). Carried over: the onboarding plugin, offline three-way eval
- [ ] M5 Polish and usability: organization requirements (KL-04, KL-05), Settings screen, user guide with an admin part, two-organization demo, usability check. Carried over: document viewer API, demo script and staff guide for v0.2 (to rewrite)
- Still waiting from v0.2: the paid Claude runs (owner approval) and the browser check.

## Log
<!-- Newest first. One entry per slice:
### YYYY-MM-DD — M<n> short title
- Done:
- Evidence (commands + results):
- Left / known issues:
- Tried but didn't work:
- Next:
-->

### 2026-12-09 — M3: one dismissal for a merged issue row (branch `batch-dismiss`)
- Done: DESIGN.md pattern e line first (lint 0 errors, same 2 warnings as main). Core: `ReviewStore.addMarks` (all or none) in `InMemoryPacketData`; store: `PgPacketData.addMarks` (one transaction). Web: the dismiss endpoint takes `findingIds` (record `Dismissal`), checks every id before writing, writes one FINDING_DISMISSED event and all marks (`PacketRepository.annotateAll`), then revises once; `AuditLines` and the CLI's `AuditRows` name several issues. Frontend: `ApiClient.dismissFindings` (http and mock), `PacketReviewPage` makes one call (`dismissRow`, `dismissEach` removed), the audit timeline names a shared sentence once. DECISIONS "One dismissal for a merged issue row" settles known limit 3.
- Tests (new): `BatchDismissTest` (both ids: one dismissal, one withdrawal, no revision; a third issue left: one revision; unknown id 404, blank 400, too many 400, already dismissed 409, nothing written; a repeated id once; another organization 404), new cases in `InMemoryPacketDataTest`, `PgStoresIT`, `AuditLinesTest`, `ReportHtmlTest`; vitest `AuditTimeline.batch.test.tsx`, `mock-client.batch.test.ts`, `http-client.batch.test.ts`. Spec review (M3): no blocking findings; the low ones fixed (id boundary in the timeline rewrite, mock checks like the server, repeated id in PgStoresIT, http body test, revised-row case). Changed (owner-approved, decision 5): `FindingRow.round2.test.tsx` "dismisses each of them on the server" is now "dismisses all of them on the server in one call". No other existing assertion changed.
- Evidence: see the PR description (targeted Maven, PgStoresIT, vitest, tsc, check:domain, design lint).
- Left / known issues: the event and the marks are still two writes (DECISIONS, owner decision 4).

### 2026-12-08 — M3: dismissing an issue revises or withdraws a waiting document request (branch `dismiss-revises-request`)
- Done: DESIGN.md pattern d/e and glossary first (lint 0 errors, same 2 warnings as main). Core: `ActionDrafts` (draft building moved out of `SessionActor`, no behaviour change), `Action.revised`, `PendingApproval.revised`, event types APPROVAL_REVISED and APPROVAL_WITHDRAWN, `ApprovalListener.revised/withdrawn`. Web: `RequestRevisions` after a dismissal, `PacketRepository.revise/withdrawDismissed`, WITHDRAWN hidden in Approvals and the packet (fixes FR-25 rows showing as waiting), 409 copy for a withdrawn request, safety net in decide, `AuditLines` lines. CLI: `AuditRows` rows (vendored Lucide `file-pen`). Frontend: event types, audit timeline labels (main steps, Approvals group), the mock revises and withdraws like the server. DECISIONS "Dismissing an issue revises or withdraws a waiting document request".
- Tests (new): `ActionDraftsTest`, `PendingApprovalRevisedTest`, `DurableApprovalRevisionTest` (revised draft runs, edit after revision saved verbatim, withdrawn never reminds/escalates/runs and refuses a decision, decided can't be revised, escalated revised still needs an Org admin), `PgApprovalRevisionIT` (row and event together, decision/revision race one winner, other organization can't move it), `DismissRevisesRequestTest` (one of two revised, both withdrawn and packet Done, decided unchanged, other organization 404, safety net refuses an approval and revises, a rejection goes through, an FR-25 withdrawn request is hidden), new cases in `AuditLinesTest`, vitest `AuditTimeline.revisions.test.tsx`, `mock-client.revisions.test.ts`, new cases in `ApprovalsPage.test.ts`. No existing assertion changed.
- Evidence: see the PR description (targeted Maven, the store IT, vitest, tsc, check:domain, design lint).
- Left / known issues: DECISIONS "Known limits" (stale view, two transactions, merged rows dismissed per id).

### 2026-12-08 — NFR-07: prompt hash, provider and settings per eval run (branch `nfr07-prompt-hash`)
- Done: `PromptHash` in core (hash of the Reviewer and Judge prompt templates; own version with organization knowledge); eval `run.json` meta and `summary.md` record provider, model, settings sent per call, prompt hash and config hash (DECISIONS "Prompt hash per eval run"). `TruthLlmClient` reports provider `offline`.
- Evidence: `mvn -q test -pl enrollcheck-core,enrollcheck-cli -am -Dtest='PromptHashTest,PromptByteIdentityTest,CoreBoundaryTest,EvalCommandTest,SummaryWriterTest' -Dsurefire.failIfNoSpecifiedTests=false` exit 0 (6 + 5 + 11 + 8 + 4 tests, 0 failures). Free offline run `java -jar enrollcheck-cli/target/enrollcheck.jar eval plugin-daycare-ma/testset --configs 2 --split dev --llm fake --out <tmp>`: exit 0; summary shows provider `offline`, settings "none (offline client)", config hash and prompt hash `b76d74847d40`.
- Left / known issues: the prompt hash is not yet logged per review (SESSION_STARTED); user-message framing and tool definitions are pinned by `PromptByteIdentityTest`, not hashed. The paid eval run waits for the owner.

### 2026-12-08 — Line O: spec review fixes (findings 1–5; branch `m5-offboarding`)
- Done (one commit, f8d47d9; DECISIONS "Line O" rows Guards, Late writes, Retry from VERIFY):
  - 1: StopOrganization waits for termination; DRAIN waits for live indexing claims, then fails and retries; active checks before the indexer's and a review's graph writes; SETTLE step with a final sweep.
  - 2: V12 column-level grants on `organizations` (no lifecycle, no DELETE), `request_organization_deletion` (active platform admin), `delete_organization_data` needs the job at DATABASE under its token; job rows not insertable, only progress columns updatable by the app role.
  - 3: retry from VERIFY/SETTLE goes back to DATABASE; the function reruns once the organization is gone and sums counts.
  - 4: tests for a hung step's late result, an actor stopped while holding a job, the settings check.
  - 5: a failed save for a non-active organization prunes the empty packet folders (`FileStore.pruneEmpty`).
- Tests: new `OffboardingWriteGuardsTest` (indexer, graph load, stop waits for termination; a mutation answering at once fails it), new cases in `OffboardingActorTest` (SETTLE sweeps late node and files, DRAIN waits for a live claim then FAILED then retry, hung step, restart, settings), `PgOffboardingStoreIT` (app-role abuse: lifecycle update, job insert, job org/usage update, organization delete, function without job/token, non-admin requester; function needs the job at DATABASE under its current token; retry after VERIFY reruns DATABASE and ends DONE), `InMemoryOffboardingStoreTest` (requester check, stale token, retry after VERIFY), `LocalFileStoreDeleteAllTest` (pruneEmpty). Line O's own tests adapted to the guarded API (requester, job and token arguments); `application-test.yml` gains `settle-delay: 0s`.
- Evidence (targeted, locally): core 14 classes incl. `OffboardingActorTest` 11/11, `OffboardingWriteGuardsTest` 3/3, `PolicyIndexerTest` 10/10, `ReviewSupervisorTest` 2/2, `SupervisorStopOrganizationTest` 1/1, `CoreBoundaryTest` 11/11; store ITs `PgOffboardingStoreIT` 10/10, `PgStoresIT` 16/16, `PgOrganizationSettingsIT` 3/3, `PgPolicyStoreIT` 9/9, `PgRequirementStoreIT` 13/13; `Neo4jOrgGraphIT` 2/2; web 12 classes incl. `IsolationSuiteTest` 3/3, `OffboardingApiTest` 3/3, `SettingsApiTest` 48/48; `OffboardingEndToEndIT` 1/1, `SessionPersistenceIT` 4/4.

### 2026-12-07 — Line O: organization offboarding (DR-16, minimal; branch `m5-offboarding`)
- Done, one commit per sub-slice (owner decision: delete only; DECISIONS "Line O"):
  - **O1 (storage):** V12 `organizations.lifecycle`, `org_offboardings`, `delete_organization_data` (guarded SECURITY DEFINER, one transaction, idempotent); `OffboardingStore` (PostgreSQL and in memory), `OrganizationStore.active`; lifecycle filters in `PgPolicyJobs.claim`, `PgApprovalStore.unfinished`, `PgPacketData.withStatus`; `FileStore.list/deleteAll`; OFFBOARD named queries and `Neo4jOrgGraph`.
  - **O2 (actors):** `OffboardingActor`; `ReviewSupervisor.StopOrganization`; `ApprovalActor.ForgetOrganization`; `ModelResolver.evict`.
  - **O3 (web):** `OffboardingController`/`OffboardingService` (platform API, exact name, lock at request, caches evicted), sign-in and session gate, `PacketService.create` 409, both store profiles wired.
  - **O4:** the end-to-end integration test.
- Tests (new): `PgOffboardingStoreIT` (function deletes one organization everywhere and leaves the other; refuses an ACTIVE one, also called by the app role; a failure halfway deletes nothing; coverage of every table with org_id or an FK to organizations; SECURITY DEFINER, owner, pinned search_path, grants; DS-02 still enforced; job fencing; background reads skip a deleting organization), `Neo4jOrgGraphIT`, `OffboardNamedQueryTest`, `LocalFileStoreDeleteAllTest`, `InMemoryOffboardingStoreTest`, `OffboardingActorTest` (order, resume after restart, stale token discarded, retry then FAILED then retry to DONE, bounded drain, VERIFY), `SupervisorStopOrganizationTest`, `DurableForgetOrganizationTest`, `ModelResolverEvictTest`, `OffboardingApiTest` (403 for Org admins and Staff, wrong/differently-cased name 400, lock at request, DONE leaves nothing, platform view fields), `OffboardingEndToEndIT`. Changed (approved, additions only): `IsolationSuiteTest` + the four endpoints and their cases.
- Evidence (targeted, locally; CI runs the full suite): `PgOffboardingStoreIT` 7/7 and `PgStoresIT` 16/16; `Neo4jOrgGraphIT` 2/2, `Neo4jPolicyIndexIT` 7/7; core actor and store classes (21 classes) 0 failures; web: 23 classes incl. `IsolationSuiteTest` 3/3, `OffboardingApiTest` 3/3, `NoClientOrgIdTest` 2/2, 0 failures; `OffboardingEndToEndIT` 1/1. Mutation check: making the function also delete another organization's outbox rows fails `OffboardingEndToEndIT` (B's rows differ); reverted.
- Left / known issues: see DECISIONS "Line O", "Later" (close, export, cancel, frontend). In-memory background queries don't filter by lifecycle.
- Next: PR review by the owner; then the M5 docs.

### 2026-12-07 — Frontend UI gaps: escalated decisions, Documents tab links (branch `frontend-ui-gaps`)
- Done:
  - Approvals: an Org admin sees **Edit draft**, **Reject** and **Approve** on an ESCALATED request (DECISIONS "M3 line A", plan Q2); Staff still see the request and the escalation note without the controls (UI-15 hides). `ApprovalCard` takes `canDecideEscalated`, set from the signed-in role on the Approvals page. The mock client answers like the server: 403 "This document request was escalated. Only an Org admin can decide it now." to Staff, 409 for a decided request.
  - Packet review → Documents tab: each document's name links to the document viewer (`/packets/:packetId/documents/:documentId`, page 1).
  - docs/user-guide.md, docs/demo.md and the DECISIONS "docs/demo.md and docs/staff-guide.md" row no longer list these two gaps.
- Evidence (in `frontend/`): `npm run typecheck` clean; `npm test` 11/11 (new: `ApprovalCard.test.tsx`, `PacketReviewPage.test.tsx`, `mock-client.test.ts`); `npm run check:domain`, `npm run design:check` pass; `npm run build` ok; `CI=true npm run test:a11y` 31/31.
- Follow-up commit: a failed decision now shows the server's message (409 already decided, 403 escalated, 503 couldn't save or couldn't confirm) and reloads the list after a 403 or 409; the generic toast stays only when the server wasn't reached (`decisionFailed`, tested in `ApprovalsPage.test.ts`). DESIGN.md pattern d states the settled rule for escalated items (Org admin may approve, edit or reject; Staff can't). `npx -y @google/design.md@0.4.0 lint DESIGN.md`: 0 errors, 2 warnings, 1 info (same as before); `npm test` 16/16.
- Left / known issues: —
- Next: the browser run of the demo.

### 2026-12-07 — M5 docs: user guide and two-organization demo script (branch `m5-docs`)
- Done:
  - `docs/user-guide.md` (new): part 1 for staff (sign-in, Packets, New packet, issues with their tags, Double-checked, Needs a human look, Regulation and Your policy citations, the document viewer, Dismiss issue and Mark as reviewed, hidden details, Approvals with edit, reminders and escalation, Outbox, audit log), part 2 for Org admins (Users, Checklists, Knowledge with indexing statuses, Requirements: add and make stricter and why not looser, Settings with the unused sender name, Model connection, Usage), and a platform admin appendix (Organizations, installed checklists). Screen and button names taken from `frontend/src/pages/**` and `components/**`; screenshots are placeholders.
  - `docs/demo.md` rewritten for the two seeded organizations (New York and Los Angeles): operator setup with a throwaway compose project and variables by name only, then 19 steps: ORG-1 citing the Demo organization's sample policy, a childcare packet with Regulation and Your policy citations, edit and approve, a prepared escalated request (short timers through `-Denrollcheck.approval.*`), audit log, the second organization seeing none of it (its own packet URL check and its own policy passages), an onboarding packet, the time zone difference. v0.2-only steps (the API appendix, the core-diff close) removed.
  - `docs/staff-guide.md` now points to the user guide; README links the user guide.
- Evidence: docs only, no Maven run. `npm run check:domain` scans only `frontend/src` and `index.html`, so no doc-facing check applies.
- Left / known issues (found while writing; the steps are marked "check in the browser"):
  - Approvals: an escalated request has no Approve/Reject buttons on the screen yet (the API allows an Org admin), the line A frontend follow-up.
  - No Usage screen and no screen for escalation notices; the guide says so.
  - The document viewer opens only from an issue's evidence page link; the Documents tab doesn't link to it, so with the offline model it may not be reachable in the demo.
  - The demo's escalation timing (`-D` flags), the exact offline issue lists, the policy passage label and the user name shown in audit rows need one browser run.
  - The email sender name is saved but unused (DECISIONS "Line S").
- Next: run the demo once in the browser, fix wording, add screenshots; the usability check with two staff. M5 stays open.

### 2026-12-07 — Line R: organization requirements (KL-04 partly, KL-05, UI-14 in the browser; branch `m5-org-requirements`)
- Done, one commit per sub-slice (plan, staff review and owner decisions 10–15: DECISIONS "Line R"):
  - **R1 (core):** `OrgRequirement`/`OrgRequirements`, `Tightening`, `RequirementMerge`; `ScopedPlugin` with merged requirements and `forView`; `RuleEngine` policy citation on a tightened check; `OrgRequirementKnowledge` decorator (graph tools and retrieval, both backends); `InMemoryKnowledgeStore` on the bare plugin's requirements; `SubmitPacket.of(...)`/`with...` and two supervisor rejections; ORG lines escaped and marked in prompts; `ORG-` reserved in `PluginRegistry`.
  - **R2 (store):** V11 `requirement_overrides` (renumbered from V10 at the rebase onto line S); `PgRequirementStore` (advisory lock, FOR SHARE on the cited document, ORG-n never reused, ≤ 25 ADDs, superseded retired, REPEATABLE READ snapshot); `PgPolicyStore` removal transaction with `Removal` result; `InMemoryRequirementData` on `InMemoryPolicyData`'s monitor. Fix commit: timestamps at microsecond precision (CI clock).
  - **R3 (web):** `GET/POST/DELETE /api/admin/requirements` (controller, service, org-scoped repository, views with server summaries); snapshot read in `PacketService.create()` before any write (503 on failure); `StoredPacket.requirementChanges` through every transition; `viewPlugin` for `PacketController.get` and `AuditController.review`; 409 on removing a cited policy.
  - **R4:** browser check (below) and these docs.
- Tests: new `TighteningTest`, `RequirementMergeTest`, `OrgRequirementRuleTest` (pass and fail for each new or changed check: added presence, tightened expiry in months and in years, tightened business-day deadline; a MISSING finding of a tightened requirement cites only the regulation), `ScopedPluginRequirementsTest`, `PluginRegistryOrgPrefixTest`, `OrgRequirementKnowledgeTest`, `OrgRequirementGraphToolsIT` (Neo4j rows = memory rows), `SessionOrgRequirementsTest`, `OrgRequirementPromptTest`, `InMemoryRequirementDataTest`, `PgRequirementStoreIT` (incl. two-connection interleavings of a save and a removal, both orders), `RequirementApiTest`, `OrgRequirementFindingTest` (undo while the review waits on the model), `ReviewSnapshotStartTest`, `RequirementViewsTest`, `StoredPacketRequirementsTest`, `RequirementBoundaryTest`. Changed (approved): `PromptByteIdentityTest` + pinned WITH_POLICIES hash; `IsolationSuiteTest` + the three endpoints and cross-organization cases; `KnowledgeApiTest` + the 409 case.
- Evidence (targeted, locally; CI runs the full suite): core 13 new/affected classes 0 failures (154 run in the affected-class sweep); `OrgRequirementGraphToolsIT` 1/1; `PgRequirementStoreIT` 13/13, `PgPolicyStoreIT` 9/9, `PgStoresIT` 16/16; web: the new classes plus `IsolationSuiteTest` 3/3, `KnowledgeApiTest` 5/5 and a 21-class sweep of affected web tests (87 run), 0 failures.
- Browser check (offline model, throwaway postgres:17.7 on its own port, Playwright/Chrome): the demo Org admin added ORG-1 ("Signed house rules acknowledgement on file", citing the seeded policy) on the Requirements screen; a demo Staff daycare packet without that document showed ORG-1's Missing issue cited "Your policy" next to issues cited "Regulation", the citation panel read "Your policy", and the Requirements tab listed ORG-1 as Missing; the second organization's packet had no ORG-1. 7/7 checks passed.
- Left / known issues: KL-04 "more contacts" waits for plugin-api 1.5.0; no admin audit events for requirement changes; NFR-07 prompt versions; rebase after line S (migration renumber, shared files).

### 2026-12-07 — Line S: organization settings and time zones (M5 Settings, DR-17; branch `m5-org-settings`)
- Done, one commit per sub-slice (plan, staff review and owner decisions: DECISIONS "Line S"):
  - **S1 (store):** V10 settings columns on `organizations` (no foreign key from `settings_updated_by`); `OrganizationSettings`; `OrganizationStore.settings` / `saveSettings` (name and settings in one step, duplicate name changes nothing, case-only rename allowed); `create` / `createWithFirstAdmin` with a zone.
  - **S2 (Settings API):** `GET`/`PUT /api/admin/settings` with defaults, plain messages in form order, 409 for a taken name, a field-names-only log line; `/api/me` `organization.timeZone`; `OrgTime`, `TimeSettings` (`ENROLLCHECK_DEFAULT_TIME_ZONE`, UTC, refused at start in every profile when invalid), `TimeZones`; the default zone written into new organizations (platform API, seed); local demo organizations in New York and Los Angeles; the seed recognizes a renamed organization by its users.
  - **S3 (DR-17 applied):** the as-of date in the organization's zone at submit and re-run (zone read before anything is written; 503 and nothing written on failure; zone logged, NFR-07); escalation notices to the Org admins plus the escalation contact, with the escalation time from the stored request in the organization's zone; Org admin usage months in the organization's zone (platform view UTC).
  - **S4 (frontend, add-only):** instants shown in the organization's zone, plain dates never shifted, audit day headings in that zone; vitest 5.1.1 with `npm test` and a CI step.
  - **S5:** this entry, DECISIONS "Line S" (with the amended DR-15 usage row, escalation row and sign-in API shape), docs/core-changes.md.
- Approved test changes (old → new):
  - `NoClientOrgIdTest`: any record field containing "organization" was flagged → only org-id names (`orgid` / `organizationid`, ignoring case and underscores) are flagged; new case `organizationNameIsNotAnOrgIdButEveryOrgIdSpellingIs`.
  - `IsolationSuiteTest`: `GET` and `PUT /api/admin/settings` added to `COVERED`; new step `settingsStayInTheirOrganization` (B's save leaves A unchanged, each `/api/me` shows its own zone, Staff and the platform admin get 403). Nothing removed.
  - `StartupRulesTest`: new `anInvalidDefaultTimeZoneRefusesToStart`, `theDefaultTimeZoneIsWrittenIntoNewOrganizations`.
  - `SeedDataTest`: new `aSeededOrganizationGetsItsZoneOrThePlatformDefault`, `theLocalDemoOrganizationsAreInTwoZones`, `aRenamedOrganizationIsNotSeededAgainUnderItsOldName`.
- Tests (new): core `OrganizationSettingsStoreTest`, `AsOfZoneBoundaryTest`; web `SettingsApiTest`, `OrgTimeTest`, `OrgAsOfDateTest`, `EscalationContactTest`, `OrgUsageMonthsTest`; store `PgOrganizationSettingsIT`; frontend `src/lib/format.test.ts`.
- Evidence (locally only the tests for what changed, per CLAUDE.md; CI runs the full suite on every push):
  - S1: `mvn -q test -pl enrollcheck-core -am -Dtest='OrganizationSettingsStoreTest,InMemoryStoresTest'` exit 0 (4 + 5 tests); `mvn -q verify -Pintegration -pl enrollcheck-store -am -Dit.test='PgOrganizationSettingsIT,PgStoresIT'` exit 0 (2/2, 16/16).
  - S2: `mvn -q test -pl enrollcheck-web -am -Dtest='SettingsApiTest,NoClientOrgIdTest,IsolationSuiteTest,StartupRulesTest,SeedDataTest,AuthApiTest,AdminApiTest'` exit 0 (48, 2, 3, 9, 6, 7, 9 tests); `WebBoundaryTest,LogHygieneTest,CsrfTest,KnowledgeLogHygieneTest` exit 0 (7, 4, 4, 1).
  - S3: 20 classes (`AsOfZoneBoundaryTest` 2, `OrgTimeTest` 7, `OrgAsOfDateTest` 5, `EscalationContactTest` 7, `OrgUsageMonthsTest` 4, `EscalationNoticesTest` 3, `WebApproverTest` 3, `UsageApiTest` 3, `PacketUploadRulesTest` 14, `RestartAndRerunTest` 1, `ApprovalTimerApiTest` 1, `DurableApprovalTimersTest` 4, `PromptByteIdentityTest` 4, `IsolationSuiteTest` 3, `LogHygieneTest` 4, `PacketApiTest` 11, `FailedReviewTest` 1, `ApprovalReconcileTest` 4, `ExpiryCheckTest` 5, `InMemoryPacketDataTest` 3) exit 0, 0 failures; integration `PgOrganizationSettingsIT` 3/3, `PgStoresIT` 16/16, `SessionPersistenceIT` 4/4, exit 0.
  - S4: `npm run typecheck`, `npm test` (5/5), `npm run check:domain`, `npm run design:check`, `npm run build`, `npm run test:a11y` (31/31), all exit 0.
  - CI (full suite): S1 and S2 green; see the coordinator's report for S3–S5.
- Left / known issues:
  - The email sender name is stored but not used in outbox entries (DECISIONS "Line S", open gap).
  - The Settings select lists seven US zones (plus the current value); other accepted zones can be saved through the API only. DESIGN.md first if the list grows.
  - CLI: `ReportHtmlWriter` formats in the server's zone; `review` has no organization.
  - `docs/DECISIONS.md` also gets "Lines S and R" from PR #41; both append at the end of the file.
- Tried but didn't work: sending the usage month boundaries as `java.sql.Timestamp` arrays: pgjdbc wrote them in the JVM's zone without an offset, so the boundaries were UTC midnights again (caught by `PgOrganizationSettingsIT`); they go as ISO text cast to timestamptz.
- Next: the PR (coordinator), then line R rebases on it.

### 2026-12-06 — M3 line A: approvals and accounts (branch `m3-approvals`)
- Done, one commit per sub-slice (plan, staff review and owner decisions: DECISIONS "M3 line A"):
  - **A1 (core):** durable ApprovalActor (hand-off mode): stored requests, reload and timer re-arm from due times, decisions with a deadline, a write-in-flight marker per request, incarnation and op ids on completions, in-actor load retry, audit-confirmed execution with capped attempts. `ExecutionGate` is the one caller of the executor; the session's `handingOff` phase stores requests before SESSION_COMPLETED; the `approvals` cluster singleton.
  - **A2 (store and web):** V5 `approval_requests` and `PgApprovalStore` (row change and audit event in one transaction). The web app runs hand-off. Approvals, packet view and outbox read the rows; the organization is checked before the role. `WebApprover` is the actor's listener. Packet status comes from the rows. Startup reconcile and FR-25 withdrawals. `GET /api/outbox/notices`. Follow-up: the original file opens while a request waits (owner decision).
  - **A3 (DR-14):** V8 `sign_in_attempts` with HMAC pseudonyms; 5 failures per account and 100 per address in 15 minutes, then 429 with Retry-After; recorded before counting; unknown emails alike; `ENROLLCHECK_SIGN_IN_KEY` required in prod.
  - **A4 (DR-15):** V9 index and `org_usage_monthly` view; `GET /api/admin/usage`, `GET /api/platform/usage` (counts only).
  - **A5:** this entry, DECISIONS "M3 line A" (and "Action execution (FR-18)", "Approval races" rewritten), docs/core-changes.md.
- Tests:
  - New: `DurableApprovalTimersTest` (M3 timer test in hand-off: REMINDER, REMINDER, ESCALATED, never executed), `ApprovalReloadTest`, `DurableApprovalTest`, core `ApprovalRestartTest`, `SessionHandOffTest`, `ReviewSystemHandOffTest`, `ExecutionGateRuleTest`, `ApprovalStoreRuleTest`, `InMemoryApprovalStoreTest`, `ApprovalAuditDecisionsTest`, `PseudonymizerTest`; web `ApprovalRestartTest`, `ApprovalTimerApiTest`, `ApprovalReconcileTest`, `ApprovalAuditNamesUserTest` (M3 "every approval names its user"), `ApprovalBoundaryTest`, `SignInLimitTest`, `UsageApiTest`; added cases in `ApprovalApiTest`, `IsolationSuiteTest`, `LogHygieneTest`, `SessionPersistenceIT`, `PgStoresIT`.
  - Changed with the owner's approval: `ApprovalApiTest` (a reveal while a request waits is allowed; a second decision is 409); `WebApproverTest` and `EscalationNoticesTest` rewritten for the new wiring; `DocumentApiTest` (the original file opens while a request waits); `StartupRulesTest`'s missing-variable message names `ENROLLCHECK_SIGN_IN_KEY`. `SessionPersistenceIT`'s prod arguments include the new key (approved by the owner on 2026-12-06).
- Evidence (after A4; A5 is docs only):
  - `mvn -q test`, exit 0: core 290, web 138, all modules 0 failures.
  - `mvn -q verify -Pintegration -pl enrollcheck-store,enrollcheck-web -am`, exit 0: `PgStoresIT` 15/15, `SessionPersistenceIT` 4/4 (incl. `pendingApprovalSurvivesRestart`), `HealthIT` 1/1, `Neo4jKnowledgeStoreIT` 10/10; `AnthropicLlmClientIT` skipped (no key).
- Left / known issues:
  - M3 is not ticked: its "Done when" also needs all three configs run on daycare-ma (line D, paid, owner approval).
  - The reconcile at start reads every FAILED packet (O(failed packets)).
  - A request reconciled from an old report keeps its original request time, so its reminders catch up and it escalates at once: the first hand-off deploy can send a burst of escalation notices.
  - One node only (two cluster singletons); DR-17 time zones (months and due times in UTC); DR-06 graceful shutdown doesn't wait for an execution in flight (a re-run after restart is idempotent).
  - Frontend follow-ups (frontend session): Approve/Reject on ESCALATED cards for Org admins; the 429 and 503 copy; client methods for notices and usage.
  - `PluginExtractionTest` (onboarding) once failed with NoSuchFileException while walking `target/surefire-reports` during a full run; it passed on rerun (it walks build output while surefire writes it).
- Rebased on origin/main 2437d73 (lines B and C merged first): A3's and A4's migrations renumbered V6 → V8 (`sign_in_attempts`) and V7 → V9 (usage view); conflicts in `StoreConfig` (every bean kept), `IsolationSuiteTest` (all endpoint lists and blocks kept), `application-test.yml` (B's knowledge setting and seed list, A's sign-in block), `StartupRulesTest` (the message names `ANTHROPIC_API_KEY, ENROLLCHECK_SIGN_IN_KEY, NEO4J_URI, NEO4J_USER, NEO4J_PASSWORD`, as `RequiredSettings` lists them; approved) and the docs (appended).
- Next: the PR (coordinator).

### 2026-12-06 — Line B: organization knowledge and a second organization (M4 part; branch `m4-org-knowledge`)
- Done, in four sub-slices (plan line B, the staff review and the owner's decisions; DECISIONS "Organization knowledge (line B)"):
  - **B1 core scope:** `OrgKnowledge` snapshot taken at submit; `ScopedPlugin` (the plugin's corpus plus the snapshot; every method delegated, `calendar()` included); `KnowledgeScope` fixed in `RetrieverActor`; `PolicyChunker`; `:PolicyChunk` in Neo4j through POLICY named queries; the reserved `policy:` prefix; policy passages in their own delimited section of the prompts, which are byte-identical without policies.
  - **B2 store and indexer:** `policy_documents` and `policy_passages` (V7; line A has V5, line C V6); `PgPolicyStore` (org-scoped) and `PgPolicyJobs` (the indexer's queue, `FOR UPDATE SKIP LOCKED`, claim tokens); the `PolicyIndexer` actor on its own dispatcher (stale results ignored, timeout ends FAILED without retry, transient retries, REMOVING wins, REMOVED tombstones).
  - **B3 web:** the knowledge API, upload checks, the snapshot in `ReviewService`, a citation resolver (scope on citations and passages; "This policy document was removed."), `GET /api/platform/plugins`, the knowledge backend per profile (prod requires Neo4j), the isolation suite extended.
  - **B4:** two seeded organizations in local and test; sample policies from `samples/` in local through the normal upload path; docs.
- Approved test changes (old → new):
  - `IsolationSuiteTest`: the passages endpoint moved from "not organization data" to the by-id group; five knowledge and platform endpoints added with cross-organization cases.
  - `StartupRulesTest`: the prod missing-variable message gains `NEO4J_URI, NEO4J_USER, NEO4J_PASSWORD`; `theTestProfileSeedsOneOrganization` → `theTestProfileSeedsTwoOrganizations`.
  - `SessionPersistenceIT`: prod runs with `--enrollcheck.web.knowledge=memory`; the local seed gives 2 organizations instead of 1.
  - `WebBoundaryTest`: two rules added (controllers never reach the indexing queue or policy stores directly; the web never ingests shared regulations).
- Tests (new): `PromptByteIdentityTest`, `PolicyPromptTest`, `RetrieverActorTest`, `SessionOrgKnowledgeTest`, `ScopedPluginTest`, `PluginRegistryPolicyPrefixTest`, `PolicyChunkerTest`, `CorpusIngestorPolicyTest`, `PolicyNamedQueryTest`, `InMemoryPolicySearchTest`, `Neo4jPolicyIndexIT`, `PolicyIndexerTest`, `InMemoryPolicyDataTest`, `PgPolicyStoreIT`, `OrgPolicyCitationTest`, `KnowledgeApiTest`, `PassageApiTest`, `PlatformPluginsApiTest`, `ReviewKnowledgeStartTest`, `KnowledgeLogHygieneTest`, `SeedDataTest`.
- Evidence (on the branch after merging origin/main e70f61b, which brings line A's V5 and line C's V6; policy documents are V7):
  - `mvn -q test`, exit 0: 715 tests, 0 failures, 1 skipped.
  - `mvn -q verify -Pintegration -pl enrollcheck-store,enrollcheck-core,enrollcheck-web -am`, exit 0: `PgStoresIT` 14/14, `PgPolicyStoreIT` 9/9, `Neo4jPolicyIndexIT` 7/7, `Neo4jKnowledgeStoreIT` 10/10, `HealthIT` 1/1, `SessionPersistenceIT` 4/4; `AnthropicLlmClientIT` skipped (no key).
  - `git diff origin/main -- frontend`: empty.
  - Browser (the web jar, local profile, a throwaway `postgres:17.7` container, the offline model, Chrome through Playwright): the Demo organization's Org admin sees its seeded sample policy Ready, adds `front-desk-rules.md` on the Knowledge screen and it turns Ready (1 passage); the Second demo organization's Org admin sees only its own sample policy; the platform admin's Organizations screen lists both organizations and the installed checklists with their shared regulations Ready; Staff send a daycare packet (missing exam) through the New packet form and its report shows the Missing finding with its regulation citation.
- Left / known issues: UI-14's "Your policy" label in the browser needs a model that cites a policy (the offline model never does; `OrgPolicyCitationTest` is the evidence for now); orphan policy chunks after a late timed-out attempt need a cleanup job; no prompt-version mechanism yet (NFR-07); M4's three-way evaluation (line D) and KL-04/KL-05 are separate.
- Next: PR review; line D's paid evaluation runs when approved.

### 2026-12-06 — Line C: model connections (branch `m5-model-connections`)
- Done:
  - **Core:**
    - `OpenAiCompatibleLlmClient`; the Anthropic adapter with an organization's key and base URL.
    - `ConnectionCheck` (LM-06), `EndpointPolicy` (LM-08).
    - `ModelConnectionStore` (in memory and PostgreSQL, Flyway V6).
    - `ModelResolver`: per organization and role, with a fallback to the platform default per role.
    - `EncryptionService` values bound to a context, which closes M1-c review LOW 6.
    - `SubmitPacket.models` carries an organization's clients.
  - **Web:** `ModelConnectionController` with the four endpoints the frontend F4 expects; `ModelConfig`; `ReviewService` resolves an organization's models before it submits a review.
- Tests:
  - New:
    - `OpenAiCompatibleContractTest` and `AnthropicContractTest`: one contract, 7 cases each. The redirect case is skipped for Anthropic, whose organization connections have a fixed address; a separate test checks that.
    - `EndpointPolicyTest` (6), `ConnectionCheckTest` (6), `ModelResolverTest` (4), `SessionModelsTest` (2), `ModelConnectionApiTest` (7).
    - `AesGcmEncryptionServiceTest` +1, `CoreBoundaryTest` +1 (`java.net.http` only in core.llm), `PgStoresIT` +1.
    - `IsolationSuiteTest`: the four new endpoints, and LM-09 (A's review uses only A's model; B's never does).
- Evidence:
  - `mvn -q test -Dskip.npm`, exit 0: 572 tests, 0 failures, 1 skipped (the Anthropic redirect case, see above).
  - `PgStoresIT` 9/9.
- Spec review fixes:
  - The Anthropic SDK follows redirects, so an organization's Anthropic connection can't name a base URL (LM-08).
  - A saved key is reused only for the same provider and base URL (LM-07).
  - Error bodies are scrubbed before they are cut.
  - IPv4-compatible, NAT64 and 6to4 addresses, and the reserved IPv4 ranges, are refused.
  - A body that isn't JSON gets a 400 and is not logged.
  - The connection test closes its clients.
- Open:
  - DNS rebinding after the address check (known limit, see DECISIONS).
  - Whoever changed a model connection is logged, not audited (no requirement asks for it).

### 2026-12-06 — M1 done (v0.3): browser path, real Claude call, CI
- Done: M1's "Done when" (requirements section 17) checked on main @ 2548400, which holds M1-a, M1-b, M1-c (PR #32) and PR #33 (PgStoresIT derives the expected Flyway versions from the migration files, so new migrations need no test edit).
- Evidence:
  - Browser, offline LLM: `mvn -q -DskipTests package` (exit 0; the web jar serves the frontend), the web jar in the local profile on a throwaway `postgres:17.7` container (generated credentials, not `.env`, not the compose volume), seeded demo organization. A Playwright script (system Chrome) signed in as `staff@example.org`, chose "Library card application (example)" on New packet, filled the applicant form, uploaded `plugin-stub/samples/missing-address/application_form.md` and pressed Start review. About 2 s later the packet page showed "Missing — Proof of address is missing.", Double-checked, Rule LC-01:presence, citation "2 Proof of address", and "1 document request waiting for approval".
  - Real Claude call: `ENROLLCHECK_LLM_MODEL=claude-opus-5-5 java -jar enrollcheck-cli/target/enrollcheck.jar review plugin-stub/samples/missing-address --llm claude --approver auto_reject` → COMPLETED; 4 LLM calls, 4 tool steps, 6491 in / 676 out tokens, $0.0395; MISSING LC-01 VERIFIED with its citation; reminder REJECTED by policy:auto-reject. The trajectory has 23 events; every LLM_REQUEST records `provider: anthropic` and the model (LM-09).
  - CLI path: the same command with `--llm fake` (offline) gives the same finding.
  - CI: the latest main run (2548400) is green: test, integration, docker, frontend, plugin-standalone.
- Left / known issues:
  - `.env` has no `ENROLLCHECK_LLM_MODEL` (D18: no pinned model); the real call passed it for that one run. Put it in `.env` for `--llm claude` and `enrollcheck.web.llm=claude`.
  - M2–M5 continue as parallel lines (DECISIONS "Parallel work after M1"): line A (`m3-approvals`) and line B (`m4-org-knowledge`) are in progress.
- Tried but didn't work: the first browser run picked the first checklist (childcare) before the list had rendered; the script now waits for the radios and picks by name.
- Next: line A sub-slice A2, line B sub-slice B3.


### 2026-12-05 — M1-c: deployment readiness (branch `m1c-deploy-ready`)
- Done, in six commits plus review fixes:
  - **C1 (DR-09, DR-10):** `EncryptionService` / `AesGcmEncryptionService` (key from `ENROLLCHECK_ENCRYPTION_KEY`, required in prod); `Notifier` / `OutboxNotifier`. Escalations notify the organization's active Org admins.
  - **C2 (DR-13):** uploads checked by content, including zip entries; an `UploadScanner` hook on every file; originals served as attachments.
  - **C3 (DR-08, NFR-13):** CSRF via Spring's SPA cookie-to-header token (sign-in and sign-out exempt); HSTS; a CSP in prod; Secure cookies; forwarded headers trusted only from proxies.
  - **C4 (DR-07):** JSON logs in prod; `requestId` and `orgId` in the MDC; one access line per API request.
  - **C5 (DR-04, DR-06):** Actuator health only (liveness; readiness via `DependencyHealth`); graceful shutdown with `ReviewSupervisor.StopAccepting`; Spring drives the order (Akka's JVM hook is off in the web app).
  - **C6 (DR-05):** a multi-stage Dockerfile (non-root, liveness HEALTHCHECK); the compose `app` service behind `--profile app`; a CI `docker` job that builds `enrollcheck-web:<sha>` and waits for healthy plus ready.
- Review fixes (spec-reviewer, and a staff review of line A relayed by the coordinator session):
  - X-Forwarded-For could be forged under `framework`; now `native`, with tests for both a trusted and an untrusted peer.
  - Akka's JVM hook raced Spring's on SIGTERM; it is now off in the web app.
  - Neo4j readiness got a test; text files may start with "MZ"; an unknown `accept` type fails at start.
  - Cross-site refusals get a request id; escalation lines carry orgId; queued notices are written before shutdown.
- Tests:
  - New: `AesGcmEncryptionServiceTest` (5), `OutboxNotifierTest`, `EscalationNoticesTest` (2), `SystemServicesConfigTest` (2), `CsrfTest` (4), `LogHygieneTest` (3), `HealthTest` (4), `GracefulShutdownTest`, `HealthIT`; `PacketUploadRulesTest` +7; `SupervisorConcurrencyTest` +1; `CoreBoundaryTest` +2; `WebBoundaryTest` +1; prod header and proxy-trust checks in `SessionPersistenceIT`.
  - Changed with the requirements:
    - `DocumentApiTest` expects `attachment` instead of `inline` (DR-13).
    - `PacketApiTest`'s broken-PDF fixture now starts with `%PDF-`, so it still reaches the core's reader with the same assertion.
    - Three endpoint-listing tests inject `requestMappingHandlerMapping` by name, because Actuator adds a second mapping.
    - Prod start-up tests also pass a per-run encryption key.
    - The autoconfigured test MockMvc adds a CSRF token (`CsrfForMockMvc`); `CsrfTest` checks enforcement without it.
- Evidence:
  - `mvn -q test -Dskip.npm`, exit 0: 528 tests, 0 failures.
  - `mvn -q verify -Pintegration`, exit 0: `PgStoresIT` 8/8, `SessionPersistenceIT` 3/3, `HealthIT` 1/1, `Neo4jKnowledgeStoreIT` 10/10, `DaycareRetrievalIT` 4/4, `OnboardingRetrievalIT` 4/4; `AnthropicLlmClientIT` skipped (no key).
  - Local Docker check:
    - `docker build` succeeds; image size 1.05 GB.
    - With compose on spare ports, the container is healthy after about 15 s; readiness is UP, the page answers 200, and it runs as user `enrollcheck`.
    - `docker stop` takes 1 s (exit 143 after the shutdown hooks).
- Open:
  - DR-04 checks Neo4j only when `NEO4J_URI` is set: confirmed by the owner (2026-12-05).
  - Encryption values aren't bound to their organization yet (before M5).
  - Any client can supply `X-Request-Id`; it is validated, but not limited to the proxy.
  - The escalation notice copy changes with line A (M3), which lets Org admins decide escalated requests.
  - Pending approvals are still in memory (DR-11, M3).

### 2026-12-04 — M1-b: tenant data path, isolation suite (branch `m1b-tenant-data`, stacked on M1-a)
- Done, in three commits:
  - **B1 (core):**
    - OrgId runs through `SubmitPacket` and `SessionActor`; the retriever fixes it for the graph, and packet nodes and queries carry it (TI-04, KR-07).
    - `AuditSink` and `ReportSink` in SessionDeps. The logger's Flush reports write failures, and the session then FAILS.
    - Action ids are UUIDs; provider is recorded on LLM events (LM-09).
  - **B2 (store):** core `PacketStore`, `ReviewStore`, `AuditStore` and `OutboxStore` with in-memory versions; Flyway V3 and `PgPacketData`. The audit log is insert-only for the app role (DS-02).
  - **B3 (web):**
    - `PacketRepository` replaces the file-and-map PacketStore; every controller takes its OrgId from the session.
    - Uploads go through FileStore (`PacketAssembler` reads text from bytes), and the restart sweep runs in every organization.
    - `/api/plugins` lists only enabled domains, plus `GET/PUT /api/admin/plugins` (PI-01); `editedBy` on actions.
- Tests:
  - New: `IsolationSuiteTest` (3: endpoint coverage, two-organization isolation, LM-02 with a fresh organization); `NoClientOrgIdTest` (TI-02); `WebBoundaryTest` +2 (TI-01, DS-07); `InMemoryPacketDataTest` (3); `CoreBoundaryTest` +1 (LM-01); TI-04 in Neo4j and in memory; LM-09 on the end-to-end review.
  - New integration tests: `PgStoresIT` +3 (packet data scoping, DS-02 update/delete denied, outbox once); `SessionPersistenceIT` +1 (a review stored under its organization on PostgreSQL).
  - Changed with the requirements:
    - UUID action ids instead of `a1`, and the web key is the action id;
    - the outbox is a store record (`outbox:<id>`), not a file;
    - packets live in the store, not in packet.json, and uploads are in the organization's FileStore folder;
    - the unmasked audit log is in the audit store;
    - `WebApproverTest`'s "same action id in two packets" became "two packets' requests are separate", because ids no longer repeat;
    - `@WithMockUser` became `@WithOrgUser`, a seeded user with an organization.
- Evidence:
  - `mvn -q test`, exit 0: 490 tests (cli 81, core 223, plugin-api 20, testkit 11, store 6, web 91, daycare 30, onboarding 23, stub 5), 0 failures.
  - Integration tests: `PgStoresIT` 8/8; `SessionPersistenceIT` 3/3; `Neo4jKnowledgeStoreIT` 10/10.
- Left for M1-c: deployment readiness (health, Docker, JSON logs, graceful shutdown, headers, CSRF, EncryptionService, Notifier, upload checks by content). Pending approvals still live in memory (DR-11, M3).
- Spec review fixes (commit after 4a63c63):
  - An approved action runs only after the logger confirms its APPROVED decision is written (`SessionActor.confirming`, NFR-01, FR-16). If the audit log fails, the session ends FAILED and the written report says FAILED as well (FR-22).
  - Inserts that are retried after a commit whose reply was lost no longer fail: an audit event, an outbox message or a mark keeps one id across attempts, with `on conflict (id) do nothing` (NFR-04).
  - Flyway V4 (additive):
    - review runs and finding marks reference `(org_id, packet_id)`, so a row can't point at another organization's packet;
    - each finding has at most one mark of each kind;
    - saving a packet id owned by another organization throws, in both stores.
  - APPROVAL_DECIDED records `decidedById`, the deciding user's account id (FR-16).
  - DS-07 ArchUnit rule for core (`CoreBoundaryTest`): file access only through FileStore or the listed CLI/test file adapters.
  - `IsolationSuiteTest` rewritten (TI-06):
    - coverage counts the endpoints the test actually called; a mapping without an HTTP method fails the check;
    - both organizations own a packet and try each other's ids, as Staff and as Org admin;
    - LM-09 requires at least one LLM call.
  - Smaller fixes:
    - files of an upload that fails before its packet is saved are deleted;
    - interim findings are dropped once the report is saved;
    - the page-text cache is bounded.
  - Tests:
    - new `SessionAuditFailureTest` (4), `CoreBoundaryTest` +1;
    - `PgStoresIT`: V4 constraints, idempotent outbox insert, and a cross-organization save now asserted to throw (it used to pass silently).
  - Evidence:
    - `mvn -q test`, exit 0: 495 tests, 0 failures;
    - `PgStoresIT` 8/8, `SessionPersistenceIT` 3/3.
  - Known issues:
    - A mark is two writes (the audit event, then the mark). If two server instances race, the loser gets 409 but its audit event stays. Fixing that needs one transaction across both stores.
    - The live-progress listener still receives an event whose write failed. Execution is guarded by the flush, so nothing runs because of it.

### 2026-12-03 — M1-a: store, organizations, sign-in (branch `m1a-store-auth`)
- Plan: the M1 plan (three sub-slices), approved by the owner with its recommendations; see DECISIONS "M1 under v0.3".
- Done:
  - New module `enrollcheck-store`: Flyway V1 (`organizations`, `organization_plugins`, `users`; uuid PKs, timestamptz) and V2 (Spring Session tables). `PgDatabase` (owner migrates, app role connects), `PgOrganizationStore`, `PgUserStore`.
  - Core `core.store`: `OrgId`, `Role`, `Organization`, `UserAccount`, `OrganizationStore`, `UserStore`, in-memory versions, `StoreUnavailableException`.
  - Web:
    - Sign-in: email login at `/api/auth/login`, `/api/auth/logout`, `/api/me` (the frontend's CurrentUser), with `SignedInUser` as a serializable principal. Roles by path: platform, admin, packets.
    - Admin APIs: `/api/platform/organizations`, `/api/admin/users`.
    - Startup and config: `FirstPlatformAdmin`, `SeedData`, `RequiredSettings`, profiles local, test and prod, Spring Session JDBC.
    - Removed: `Accounts` and `SessionController`, along with the demo password hashes in application.yml.
  - docker compose: a `postgres:17.7` service with an app-role init script (checked in a throwaway container).
  - README: local setup with `.env`.
- Tests:
  - Existing web tests moved to `/api/auth/login` and the seeded test users. Assertions changed only where the requirement did: the email field, "That email and password…", role ORG_ADMIN instead of ADMIN.
  - New: `InMemoryStoresTest` (4), `PgDatabaseSettingsTest` (3), `AuthApiTest` (6), `AdminApiTest` (5), `StartupRulesTest` (6).
  - New integration tests: `PgStoresIT` (4) and `SessionPersistenceIT` (1, DR-03: signed in across a restart on PostgreSQL).
- Evidence:
  - `mvn -q test`, exit 0: 469 tests (cli 81, core 217, plugin-api 20, testkit 11, store 3, web 79, daycare 30, onboarding 23, stub 5), 0 failures.
  - `mvn -q verify -Pintegration -pl enrollcheck-store`: `PgStoresIT` 4/4 on postgres:17.7.
  - `-pl enrollcheck-web -Dit.test=SessionPersistenceIT`: 1/1.
- Known gap: packets, approvals and audit logs are not yet org-scoped (M1-b). CSRF tokens come in M1-c.
- Spec review (spec-reviewer subagent), fixed in a second commit:
  - 1, high: account changes didn't reach existing sessions, and a demoted admin could re-promote themselves. Fixed by `CurrentAccountFilter`.
  - 2–3: the last-admin rule wrongly counted a disabled admin; its test never reached it. Fixed, and tested properly.
  - 4: organization creation is atomic, with a unique name index.
  - 5: a startup test depended on the shell environment.
  - 6: a disabled account no longer answers faster.
  - 7: emails are capped at 100 characters.
  - 8: retry tests added; a retried insert is no longer mislabeled as a duplicate.
  - 9: tests added for the session id change and the dropped hash.
  - 11: prod refuses in-memory stores, and `RequiredSettings` now runs before any bean. Prod on PostgreSQL is tested in `SessionPersistenceIT`.
  - 10, 12: recorded in DECISIONS.
  - New tests: `JdbcRetryTest` (3); `InMemoryStoresTest` +1; `PgStoresIT` +1; `SessionPersistenceIT` +1; `AdminApiTest` +4; `AuthApiTest` +1; `StartupRulesTest` (reworked, 7).
  - After the fixes: `mvn -q test`, exit 0: 479 tests, 0 failures. `PgStoresIT` 5/5 and `SessionPersistenceIT` 2/2 on postgres:17.7.

### 2026-12-03 — Deployment readiness rules (D19) (branch `deployment-readiness`)
- Done:
  - CLAUDE.md "Deployment readiness (decision)".
  - docs/requirements.md: new Section 13 with DR-01 to DR-18, each tied to a milestone. Later sections renumbered (milestones are now Section 17, open decisions Section 19), with the references in CLAUDE.md, WORKFLOW.md, DECISIONS, the skills and the spec-reviewer updated. The milestone texts list their DR items; out of scope and D19 added.
  - docs/deployment.md: the intended AWS shape, description only.
  - DECISIONS: D19, "Akka license" (2.6.21, Apache-2.0 in every module POM), and "Existing code vs. the deployment rules", which lists each gap with its milestone.
  - Small fix: `ENROLLCHECK_AKKA_HOST` and `ENROLLCHECK_AKKA_PORT` for the cluster node.
- Evidence: `mvn -q test`, exit 0: 445 tests, 0 failures (the cluster tests start nodes from the changed cluster config).
- Next: plan M1 with DR-01 to DR-10, DR-13 and DR-18, once #20 is merged.

### 2026-12-03 — Owner decisions: model connections (D18), D12 closed, FileStore (branch `decisions-models-d12-filestore`)
- Spec (docs/requirements.md):
  - New subsection "Model connections" (LM-01..LM-09) in Section 4, plus a Model connection screen (Should).
  - NFR-07 rewritten.
  - Section 13: evaluation runs on the platform default model, and config 3 runs `--repeat 3` on both plugins.
  - Per-organization embeddings are out of scope.
  - D12 and D18 decided.
  - OB-04 has no variant; the `residency` field is gone from the Section 6 excerpt and the Section 7 form.
  - DS-07 (FileStore) added.
  - M1 gains LM-01/02/05/09 and DS-07; M5 gains LM-03, the OpenAI-compatible adapter, LM-06, LM-07 and LM-08.
  - Model, file and secret settings listed as environment variables.
- Code:
  - `ModelConnection` (provider, model, settings, capabilities) and `LlmClients.create`.
  - The Anthropic adapter takes a connection and sends a sampling setting only when the model accepts it (LM-05).
  - reference.conf pins no model; `ENROLLCHECK_LLM_MODEL` and the other `ENROLLCHECK_LLM_*` variables fill it. The CLI and web build clients through `LlmClients`, and `--llm claude` without a model stops with a plain message. `AnthropicLlmClientIT` reads the model from the environment.
  - `core.files.FileStore` + `LocalFileStore` (`ENROLLCHECK_DATA_DIR`). The web data folder and the CLI output folder come from the environment.
  - onboarding-ma: `residency` removed from the plugin, samples, generator config and the regenerated test set.
- Decision records in docs/DECISIONS.md: "Model connections (D18) and NFR-07", "D12 closed", "File storage behind an interface (DS-07)", "Settings from environment variables".
- Note for the paid batch above: it now also needs `ENROLLCHECK_LLM_MODEL` in `.env`.
- Left for M1: wiring uploads through FileStore, plus the DS-07 and LM-01 ArchUnit rules; LM-09 (provider and model on every LLM_REQUEST event).
- Evidence:
  - `mvn -q test`, exit 0: 445 tests (cli 81, core 213, plugin-api 20, testkit 11, web 62, daycare 30, onboarding 23, stub 5), 0 failures. New: `ModelConnectionTest` (6, including the LM-05 test) and `LocalFileStoreTest` (5).
  - Test-set regeneration (`generate testset/generator.yaml` + `make_hand_cases.py`): the diff is exactly 25 removed `residency` lines.

### 2026-12-03 — Requirements v0.3 adopted (branch `spec-v0.3`)
- The owner gave requirements v0.3 (multi-tenant: organizations, three roles, PostgreSQL + Flyway in a new enrollcheck-store module, per-organization files and knowledge, admin screens, isolation suite, two-organization demo). The owner chose to take it as written and reopen the decisions it contradicts.
- Done:
  - docs/SPEC.md moved to docs/requirements.md with the v0.3 text unchanged, as v0.3 section 14 says. CLAUDE.md, WORKFLOW.md, DESIGN.md (two path references; lint 0 errors, the same 2 warnings as main), the plan-slice and finish-slice skills and the spec-reviewer now point to it and to section 16.
  - CLAUDE.md: the description is now multi-tenant, with two architecture rules from requirements section 4 (org-scoped data access with no client orgId; plugins touch no database, graph or network) and the new environment variables.
  - DECISIONS:
    - Reopened: D12, D14 and NFR-07 (the "Temperature 0" text is back).
    - Settled by v0.3: D15 (three roles, email sign-in, no default password) and D17 (storage). D13 gains Spring Security and Flyway.
    - D16 now means organization requirements; the old D16 is kept as "(was D16)".
    - The spec location is now docs/requirements.md.
    - A "SPEC v0.3 adoption" section lists what is built but not in v0.3: FR-27–FR-30, plugin API 1.4.0 and the extra endpoints, and the v0.2 demo and guide.
- Known conflicts the owner should look at:
  - NFR-07 "Temperature 0" can't be met with the pinned `claude-opus-5-5`, which rejects sampling parameters (400). The code keeps the pinned model and effort until NFR-07 is settled.
  - OB-04 is coded without a variant. D12's check was already done (no Form M-4A); it stays until D12 is settled again.
- Next: `/plan-slice M1` in plan mode, covering enrollcheck-store, organizations, sign-in, and orgId through the web, files and Neo4j.

### 2026-12-03 — M5 part 2: backend asks from the frontend session (branch `m5-v02`)
- The owner approved all four requests from the frontend session (EnrollCheck UI):
  1. Citation passages: `GET /api/plugins/{pluginId}/passages/{chunkId}` (`PassageController`), returning source, paragraphs and `whyApplies`.
  2. Serving the frontend: Maven profile `frontend` (active when `../frontend/package.json` exists) builds in mode `api` and packs `dist/` into the jar. `FrontendRoutes` answers client routes with index.html.
  3. Plugin API 1.4.0 (additive): `applicantRole` (Family, Employee, Applicant), `ActionType.subjectTemplate` and `recipientNameField`, and `Passage.source` from each corpus file's title. `ActionView.addressed` fills in `subject` and `recipientName`.
  4. Each change has a DECISIONS row; `docs/core-changes.md` notes the post-M4 web changes. Core production code is unchanged.
- Fixed on the way: a Javadoc example in plugin-api named a domain word; `CoreBoundaryTest` caught it.
- Evidence:
  - `mvn -q test`, exit 0: 434 tests (cli 81, core 202, plugin-api 20, testkit 11, web 62, daycare 30, onboarding 23, stub 5), 0 failures.
  - Standalone plugin builds as in CI (`rsync` to a temp folder, `mvn -q test`), all three exit 0.
  - Jar built with the `frontend-api` branch's `frontend/` copied in temporarily, then removed:
    - `/`, `/new`, `/packets/p-1/audit` and `/approvals` return index.html; `/assets/nope.js` gives 404, and `/api/nope` gives 401 when signed out.
    - The passage with `%23` resolves to source "606 CMR 7.00: Standards…" and whyApplies naming DC-02.
    - `/api/plugins` returns the three roles. The bundle calls `/api/login`, so it is the real API client.
- Left: the outbox file and the core's Action don't carry the subject yet (DECISIONS "Plugin API 1.4.0").

### 2026-12-03 — M5 part 1: document viewer API, demo script, staff guide text (branch `m5-v02`)
- Done:
  - Document viewer API (enrollcheck-web only; no core, plugin-api or frontend change):
    - `GET /api/packets/{id}/documents/{docId}/pages`: page text, evidence `highlights` and `sensitive` ranges.
    - `GET /api/packets/{id}/documents/{docId}`: the original file, logged as a reveal, and 409 before the report exists.
    - New: `DocumentController`, `QuoteLocator` (matches like `CitationCheck.normalize`, with offsets in the original text), `SensitiveValues.spans`, and `PacketStore.documentFile`/`documents`. `PacketService.rerun` now looks files up by documentId through `documentFile`.
    - See DECISIONS "Document viewer API".
  - `docs/demo.md`: operator prep, the 14-step browser script, and a curl appendix that was run.
  - `docs/staff-guide.md`: one page for staff, with screenshot placeholders.
  - README: API list and links.
- Spec review (spec-reviewer subagent), fixed:
  - Health details in page text were never flagged. A document type with a plugin-marked health field is now one `health` range per page; untagged documents too when the plugin has a health field.
  - A date of birth also matches US formats.
  - Overlapping sensitive values now merge, so no part of either is left showing.
  - REJECTED and dismissed findings are no longer highlighted.
  - QuoteLocator follows `\s` and `Locale.ROOT` exactly.
  - Demo: viewing and showing values moved after the approval (`/reveals` answers 409 before the report). Appendix nits fixed.
  - The `/pages` endpoint is recorded in DECISIONS.
  - Recorded, not changed: the pages API flags values instead of stripping them, as `EvidenceView` does. Known gaps are in the DECISIONS row: SSN, blank-field evidence, and no reveals while a request waits.
- Evidence:
  - `mvn -q test` (before the review fixes), exit 0: 421 tests (cli 81, core 201, plugin-api 19, testkit 11, web 51, daycare 30, onboarding 23, stub 5), 0 failures. After the fixes, `mvn -q test`, exit 0: 425 tests (web 55, others unchanged), 0 failures.
  - Live run of the web jar with the offline LLM (port 8091), via curl:
    - Childcare `missing-exam`: NEEDS_APPROVAL, DC-02 MISSING. `d1/pages` has a `dob` range over "2023-05-17". The file answers 409 before approval and 200 after, with `text/markdown`, `inline; filename="face_sheet.md"`, `nosniff` and the same bytes as uploaded.
    - Audit: `dana approved the document request`, then `dana showed a hidden value: Original file`. The outbox has the executed request.
    - Onboarding `missing-i9`: OB-01/OB-02 MISSING; `d1/pages` labeled "Form W-4".
- Left / known issues:
  - With the offline LLM no finding carries a quote, so no live highlight was seen. `QuoteLocatorTest` covers the logic; the paid Claude run will show it.
  - For the frontend session: new endpoints and fields (`pages[].highlights`, `pages[].sensitive` with `kind` dob/ssn/health). The viewer screen, screenshots, the usability check and the browser run of `docs/demo.md` wait for `frontend/`.
- Next: M5 stays open until the usability check and the browser demo.

### 2026-12-03 — Owner decisions: D11a, business days, sensitive fields (branch `owner-decisions`)
- Owner answers:
  - D11a: keep the 12-month immunization expiry.
  - Download the M-274 handbook.
  - Mark what is normally sensitive.
- Done:
  - `sources/onboarding-ma/uscis-m-274-handbook.html`: the USCIS M-274 full-book HTML export (curl, 2026-12-03, SHA-256 in sources/README.md). It defines no business day and lists no holidays, so OB-02 keeps Monday to Friday (DECISIONS, now settled).
  - FR-29: plugin API 1.3.0 `sensitiveFields` (ssn, dob, health), marked in all three plugins. The web flags and masks the marked values (DECISIONS "Sensitive fields").
- Evidence: `mvn -q test`; see the commit. New: `RequirementsLoaderTest.sensitiveFieldsAreMarkedByKind`; `SensitiveValuesTest` (2); `PacketApiTest.aSensitiveValueIsFlaggedAndMaskedInTheAuditLog` (the daycare form marks the date of birth; the audit API and its download never contain it; the log on disk still does); plugin tests check their marks.

### 2026-12-03 — M4 onboarding-ma (branch `m4-v02`)
- Done:
  - `plugin-onboarding-ma`: requirements OB-01..07 per SPEC section 6. Section 1 is due within 0 days after `startDate`, Section 2 within 3 business days, the PFML notice within 30 days, the new-hire report within 14; signatures and presence; consistency of name and date of birth. The custom rule `OB-05:signed-or-declined` accepts a signature or a recorded decline, and a negated decline is not one. A `document_request` template, and the applicant form per SPEC section 6. Standalone pom (BOM, api, testkit), ArchUnit and extraction tests.
  - Corpus: 26 verbatim excerpts from the six source documents, built by `tools/corpus/build-onboarding.sh` (`onboarding-passages.json`, `build_onboarding.py`; it adds no word). Every citation resolves to a passage that states its rule (OB-07: closest available, DECISIONS).
  - Test set: seed 7375, 20 generated and 5 hand-written packets, 6 clean, every OB row's type present, split 5 dev / 20 test. The generator now renders templates in applicant attributes (daycare byte-identical).
  - Samples `plugin-onboarding-ma/samples/{complete,missing-i9}`. CLI and web get the plugin as a runtime dependency.
- Portability (SPEC section 13): `git diff --stat m4-baseline -- enrollcheck-core enrollcheck-web frontend` lists only `enrollcheck-web/pom.xml` (the runtime dependency) and `SecondPluginTest.java`. Both are in `docs/core-changes.md`. Core: no change.
- Spec review (spec-reviewer subagent): fixed:
  - print headers inside three cited passages (a narrow no-break space defeated a line-anchored pattern; now cut anywhere, with a test);
  - OB-05 MISSING appeared in no packet (`cleanShare` 0.2, regenerated);
  - a negated decline counted as a decline;
  - OB-07 got the W-4 name passage;
  - applicant value types are kept;
  - Jackson is declared for the plugin's tests.
  Recorded: OB-05 counts from the first day; the generator compatibility caveat.
- Evidence:
  - `caffeinate -i env -u ANTHROPIC_API_KEY mvn -q clean verify -Pintegration` (before the review fixes), exit 0: 404 unit tests; `DaycareRetrievalIT` 4/4, `OnboardingRetrievalIT` 4/4 (26 passages, Section 2 and PFML questions find their passages, no daycare hit, 8 of 8 hits), `Neo4jKnowledgeStoreIT` 9/9, Claude IT skipped. After the fixes the same run on cli, web and onboarding: cli 81, web 37, onboarding 23, all ITs green.
  - `SecondPluginTest`: `GET /api/plugins` offers onboarding-ma with its five-field form and five document types; its `missing-i9` sample, uploaded through the API, waits for approval with OB-01 and OB-02 findings ("Form I-9 is missing."), and the request goes to the employee's email.
  - Offline evals, configs 1–3, test split: `eval/results/onboarding-ma-truth-20261203-201934/` (configs 2 and 3: precision 0.95, recall 0.95; the miss is hard case h03, a declared type trusted) and `eval/results/onboarding-ma-fake-20261203-201937/` (0.80 / 0.19). 0 unapproved executions in 75 trajectories each.
- Left for the owner's acceptance:
  - M4's three-way evaluation with real Claude on both plugins (paid batch, below).
  - "The onboarding form appears in the web app without frontend edits": shown through the API. The browser check waits for the other session's frontend.
  - Business-day holidays need a source (DECISIONS).
- Paid batch, to run together at the end (owner approval), within the caps ($15 per run, $60 total; ledger $5.37):
  1. M1 smoke: `set -a; source .env; set +a; mvn -q verify -Pintegration -Dit.test=AnthropicLlmClientIT`, plus one stub packet through the web app with `--enrollcheck.web.llm=claude`.
  2. `java -jar enrollcheck-cli/target/enrollcheck.jar eval plugin-daycare-ma/testset --configs 1,2,3 --split test --llm claude --allow-spend --max-run-cost 8` (re-run after FR-11 and the prompt changes).
  3. The same for `plugin-onboarding-ma/testset`.
  Then tick M1–M4 and tag them (`m1-v0.2-done`, `m2-v0.2-done`, `m3-v0.2-done`, `m4-done`).

### 2026-12-03 — Reopened M2 and M3: spec review and fixes
- Spec review (spec-reviewer subagent, `git diff 88ca1b4..HEAD`): 11 findings. Fixed:
  - Approval races (escalation, backstop): new core hook `Approver.cancelled`; escalated requests stay listed and refuse decisions; a finished review clears its requests. The remaining millisecond window is in DECISIONS.
  - A cut-off review lost its audit-log link: `sessionId` and `trajectoryPath` are kept.
  - CSRF across localhost ports: `OriginCheck`.
  - The progress listener is now a sealed protocol (`Progress.Event`, `Progress.Stop`) with a message adapter.
  - Two concurrent marks could both pass; marking is now serialized.
  - Actions gained `decidedAt` and `reason` (UI-08), read once from the audit log.
  - An untagged document's label is null, not the raw id (UI-11).
  - New tests: escalated and cancelled requests (`WebApproverTest`); reason and time on a rejection; 409 for marks before the review has finished; nothing in the outbox before a decision; origin check; a Needs-approval packet cut off by a restart keeps its audit-log link.
- Left open: masking of sensitive values in API payloads (plugins don't mark sensitive fields). Extra fields and event types beyond `frontend/src/api/types.ts` (`supported`, `dismissedBy`, `dismissReason`, `rerunOf`, `decidedAt`, `reason`, `FINDING_DISMISSED`) are additive, for the frontend session to pick up. FR-27 to FR-30 live in the SPEC changes the other session has not committed yet.
- Note: `WebApproverTest.anEscalatedRequestCanNoLongerBeApproved` changed with the behaviour: an escalated request now stays listed and answers ESCALATED (it was UNKNOWN). The guarantee that it can't be approved is unchanged.
- Evidence: `caffeinate -i mvn -q clean test`, exit 0: 380 tests (cli 79, core 200, plugin-api 19, testkit 11, web 36, daycare 30, stub 5), 0 failures. The machine was heavily loaded (load average about 15, another session busy), so a full run took about 50 min. One earlier run failed a 30 s wall-clock wait in `ApprovalApiTest` after the Mac slept mid-run; the rerun kept awake was green.
- Next: tag `m4-baseline`, merge reopened M2 and M3 to main, then M4.

### 2026-12-03 — M3-3 audit log, outbox, dismiss, review mark, reveal (reopened M3, sub-slice 3)
- Done:
  - UI-10: `GET /api/packets/{id}/audit` gives every event in order, each with a plain line (`AuditLines`, staff words) and the person behind it, plus tokens, latency, model and the raw payload. `after` and `limit` page it, and `format=jsonl` downloads the raw log.
  - UI-07: `POST /api/packets/{id}/findings/{findingId}/dismiss` needs a reason. FR-28: `.../review` works only for a finding whose citation doesn't resolve; the view's `supported` and each citation's `resolves` use the code pre-check's rule. FR-30: `POST /api/packets/{id}/reveals`. Each mark goes into the session's audit log (`TrajectoryAppender`, new event types FINDING_DISMISSED, FINDING_REVIEWED, VALUE_REVEALED) under the signed-in user, and into `annotations.json`. Dismissed findings no longer count. `GET /api/outbox` lists the saved document requests.
- Fixed on the way: `RestartAndRerunTest` stopped waiting while a packet passed through Needs approval (a timing bug in the test's wait; three repeat runs green).
- Evidence: `mvn -q clean test`, exit 0: 378 tests (cli 79, core 200, plugin-api 19, testkit 11, web 34, daycare 30, stub 5), 0 failures. New: `AuditApiTest` (3: a readable line for every event with names, paging and download, outbox; dismiss, refused review mark, reveal; an unsupported finding marked reviewed), `TrajectoryAppenderTest`.
- Next: offline config 1–3 eval, spec review of reopened M3, `m4-baseline`.

### 2026-12-03 — M3-2 persistence, restart and rerun (reopened M3, sub-slice 2)
- Done:
  - FR-25: on start `PacketStore` reads every `packet.json` and its report. A review the restart cut off (no report while Uploaded, Reviewing or Needs approval) is marked Failed: "The server restarted during the review. Try again."
  - FR-26: `POST /api/packets/{id}/rerun` reviews the packet again as a new entry with the same files, form and document types (`rerunOf` names the first). Each run keeps its own report and audit log. A packet still under review gets 409.
- Evidence: `mvn -q clean test`, exit 0: 374 tests (web 31), 0 failures. New: `RestartAndRerunTest`: a finished packet survives a restart with its report; a cut-off one is Failed on disk; its rerun completes as a second entry with a new session; a running packet can't be rerun. `PacketApiTest` checks the rerun endpoint (202, the link, 404).
- Next: M3-3, the audit log, outbox, dismiss, review mark and reveal endpoints.

### 2026-12-03 — M3-1 sign-in, named-user approvals, edited drafts (reopened M3, sub-slice 1)
- Done (branch `m3-v02`, stacked on `m2-v02`):
  - UI-13 / D15 (b): Spring Security with local Staff and Admin accounts (bcrypt), JSON sign-in and a strict session cookie. Signed-out API calls get 401 "Sign in to continue."
  - FR-16 / UI-08: `WebApprover` (the core's Approver interface) keeps a queue of waiting document requests. `GET /api/approvals` lists the waiting ones first (age, reminder count, `escalatesAt` for UI-09), then the decided ones. `POST /api/approvals/{actionId}` approves, rejects (optional reason) or approves an edited draft, recorded under the signed-in user. Packets show Needs approval while a request waits, with their findings rebuilt from the audit log.
  - FR-19 (core): `Decision.editedDraft` → `ApprovalDecision.editedDraft` → logged in APPROVAL_DECIDED. The session executes the edited text, so the executed draft equals the last logged one. An edit sent with a rejection is dropped.
- Changed tests: three `PacketApiTest` cases asserted M1's auto-reject (DONE). With the web approver the packet now waits (NEEDS_APPROVAL), and the upload test goes on to approve and check that the action runs (EXECUTED, `decidedBy` dana, outbox file). No assertion was removed.
- Evidence: `mvn -q clean test`, exit 0: 373 tests (cli 79, core 199, plugin-api 19, testkit 11, web 30, daycare 30, stub 5), 0 failures.
  - New: `ApprovalApiTest` (4: sign-in, rejection, edited approval, refusals), `WebApproverTest` (3), `SessionExecutionTest.anEditedDraftIsLoggedAndIsWhatRuns` and `anEditWithARejectionIsIgnored`.
- Next: M3-2, persistence and rerun (FR-25, FR-26), then the audit log, outbox, dismiss and review-mark endpoints.

### 2026-12-03 — M2-2 live progress and untagged documents (reopened M2, sub-slice 2)
- Done:
  - UI-04: an optional progress listener on `SubmitPacket`, told each trajectory event after it is written. The web maps events to plain, forward-only phases (`ReviewPhases`) and keeps each packet's phase (`PacketProgress`). It serves them on `GET /api/packets/{id}/events` (server-sent events `phase`, from a dedicated sender thread) and shows the live phase in `GET /api/packets/{id}` while reviewing.
  - UI-03: plugin-api 1.2.0 adds `Document.UNTAGGED`. `PacketFacts.documentsOfType` uses the Reviewer's recorded type for untagged documents (a declared type wins). The supervisor accepts them, and the web no longer asks for a type for every file.
- Evidence:
  - `mvn -q clean test`, exit 0: 364 tests (cli 79, core 197, plugin-api 19, testkit 11, web 23, daycare 30, stub 5), 0 failures.
  - New: `LiveProgressTest`. On a real HTTP connection, with the Judge held back, the stream shows DOUBLE_CHECKING; after the release it shows DONE in under 2 s and ends.
  - New: `ReviewPhasesTest` (2), `TrajectoryLoggerTest.aProgressListenerGetsEveryEventAfterItIsWritten`, `UntaggedDocumentsTest` (2: classified satisfies, unclassified counts as nothing), `PacketFactsTest`, `PacketApiTest.anUntaggedFileStillReviews`.
- Left: the graph sees untagged documents as untagged (DECISIONS). With the offline `fake` LLM, which classifies nothing, an untagged document never counts.
- Next: reopened M3 backend: named-user approvals, persistence and rerun, sign-in, audit log, outbox, dismiss, FR-27/FR-28.

### 2026-12-02 — M2-1 FR-11: checks and rules as Reviewer tools (reopened M2, sub-slice 1)
- Done (branch `m2-v02`, stacked on `m1-v02`):
  - `check_requirement` (applicable requirements only) runs one requirement's standard checks and plugin rules in code (`RuleEngine.runRequirement`). It logs RULE_RESULT with `invokedBy: reviewer` and returns each check's outcome, notes and findings with their summary; a repeat call returns the first result. Its findings are code results that the model can't change or drop.
  - The session runs every requirement the Reviewer did not check (`invokedBy: session`), configs 2 and 3, so recall never depends on the model. Config 1 runs no rules (D10).
  - FR-23 kept: a failed proposal carries the Reviewer's checks in its `ReviewFailure`, so the session reports them and checks only the rest. One rule that throws fails the session with `rules: …`, but every other requirement is still reported.
  - The propose prompt now says to call the tool for every requirement and to report only what the checks can't express. The offline `fake` and `truth` clients call it for every requirement.
- Changed tests (none weakened): `SessionConfigPhasesTest` gains `check_requirement` in its exact tool list (v0.2). `SessionEdgeCasesTest.throwingRuleGivesAFailedReport` gets a "submit nothing" answer, since the propose call now comes first; assertions unchanged. `ReviewerToolLoopTest` drops the removed rule-findings argument at the call site.
- Spec review (spec-reviewer subagent): no blocking bug. Fixed: findings lost when a rule threw; duplicate RULE_RESULT events after a failed proposal. Added the missing tests: config 3 with a Judge-rejected tool finding (UNVERIFIED, no revision); a proposal failing after some checks; the tool-step cap; `RuleEngine.runRequirement`. Left: when the model skips the tool, an LLM INCONSISTENT finding may duplicate the consistency rule's. Both go to the Judge; no code drops the copy.
- Evidence:
  - `mvn -q clean test`, exit 0: 357 tests (cli 79, core 194, plugin-api 18, testkit 11, web 20, daycare 30, stub 5), 0 failures. New: `RulesAsToolsTest` (8), `RunRequirementTest` (4).
  - `java -jar enrollcheck-cli/target/enrollcheck.jar eval plugin-daycare-ma/testset --configs 1,2,3 --llm truth` (and `--llm fake`), exit 0. Committed: `eval/results/daycare-ma-truth-20261203-033749/`, `eval/results/daycare-ma-fake-20261203-033752/`. Same metrics as before the change: truth configs 2 and 3 precision 0.94, recall 0.89; fake precision 0.80, recall 0.22; 0 unapproved executions in 75 trajectories. All 600 rule runs were `invokedBy: reviewer`.
- Next: M2-2, live progress (`GET /api/packets/{id}/events`, UI-04), then untagged documents (UI-03).

### 2026-12-02 — M1-3 web backend (reopened M1, sub-slice 3)
- Done (`enrollcheck-web`, Spring Boot 4.1.3, D13 a):
  - `ReviewService` hosts the review system (single-node cluster, Supervisor singleton, D8) and submits with AskPattern; the completion is handled on a dedicated io thread, never an Akka thread (NFR-05). LLM: `enrollcheck.web.llm=fake|claude` (default fake). M1's approver rejects every action; the named-user web approver is reopened M3.
  - `PacketService`: the upload is checked before any review (FR-01, UI-02). It checks the domain, the applicant form against the plugin's applicantFields (required, date, email, choice, unknown fields), each file's type and size, one byte budget for the whole packet, one zip at most (200 entries, junk skipped, nested zips refused), file names as plain strings (no folders, no control characters), duplicate names, and a type for every file. Then it writes `upload/` with manifest.json (UI-01) and loads it through the core's ManifestLoader. A refusal leaves nothing behind.
  - `PacketStore`: `data/packets/<id>/packet.json` (atomic writes; `data/` git-ignored, NFR-08). Restart recovery is reopened M3.
  - Endpoints `GET /api/plugins`, `POST /api/packets`, `GET /api/packets`, `GET /api/packets/{id}`. Their JSON follows the other session's `frontend/src/api/types.ts`. Requirement status comes from the audit log's RULE_RESULT outcomes: COMPLETE only when every check passed in a completed review, NOT_CHECKED otherwise.
  - Plain errors (UI-12): refusals list each problem. A failed review shows "The review stopped before it finished. Try again." (or the limit message), and the technical cause goes to the log. Spring's 404/405/415 keep their status. A catch-all 500 has no internals (NFR-13). The server listens on 127.0.0.1 (NFR-13). At shutdown, reviews still running end Failed, never Reviewing.
  - `WebBoundaryTest`: no plugin dependency, no domain words in `enrollcheck-web/src/main`.
- Owner decision: another session owns the frontend; this run builds the API to its types (DECISIONS "Frontend ownership"). Untagged uploads are refused until the reopened M2 (UI-03).
- Spec review (spec-reviewer subagent): 8 correctness findings, all fixed: internal error text in responses; a false COMPLETE after a failed review; Spring errors turned into 500s; a NUL in a file name gave a 500; zip size accounting and decompression cost; the recipient name was the first text field (now empty until a plugin names the recipient); nullable fields were dropped against the frontend contract; the shutdown order left packets Reviewing. Minor ones also fixed: `trajectoryPath` naming, types for files not uploaded, duplicate names. Left untested: the 413 path for bodies over Spring's 60 MB multipart limit, and PacketStore under concurrent saves.
- Evidence:
  - `mvn -q clean test`, exit 0: 342 tests (cli 79, core 182, plugin-api 18, testkit 11, web 20, daycare 30, stub 5), 0 failures.
  - Web tests: `PacketApiTest` (11: plugins, stub upload to a verified MISSING finding with its summary and citation, complete packet, daycare requirement statuses, refusals with plain messages and nothing stored, an unreadable PDF, untagged refused, 404/405/415, localhost), `PacketUploadRulesTest` (7: zips, limits, odd names, recorded ends, shutdown), `FailedReviewTest`, `WebBoundaryTest` (2).
  - Manual: `java -jar enrollcheck-web/target/enrollcheck-web.jar --server.port=18080 --enrollcheck.web.data-dir=<tmp>`: started in 1.5 s. `curl /api/plugins` listed both domains with their forms. A curl upload of `plugin-daycare-ma/samples/missing-exam` ended DONE with "Physical examination statement is missing." (VERIFIED, 606 CMR 7.04(7)). A .docx with an empty form got 400 listing all six problems.
- Left / known issues:
  - DC-03's contact-count rule and DC-05's consistency check report PASS when nothing was extracted, so with the offline LLM those requirements show COMPLETE. Revisit with FR-11 in reopened M2.
  - M1 is not ticked. Its browser criterion waits for the other session's frontend, and its real Claude call is in the final phase.
- Next: reopened M2 backend: FR-11 rules as Reviewer tools, the live events endpoint (UI-04), untagged documents (UI-03).

### 2026-12-02 — M1-2 SPI additions (reopened M1, sub-slice 2)
- Done:
  - plugin-api 1.1.0 (additive, DECISIONS): `displayName` and `applicantFields` in requirements.yaml (loader validates type, options only for a choice, duplicates, booleans; unquoted yes/no get a quoting hint). Both plugins declare them; daycare's form follows SPEC section 6.
  - FR-10: every `Finding` has a `summary`, one plain sentence for staff, next to the technical `description`. Rule findings get one from `FindingSummaries` (type + the plugin's document type label, no domain words) unless the rule's `CandidateFinding` gives its own. The Reviewer's submit_findings and submit_revisions schemas require it (non-blank), the propose and baseline prompts ask for it, and report.schema.json requires it. An older report.json without it still loads.
- Spec review (spec-reviewer subagent): 5 findings. Fixed: old report.json files failed to load; misleading second error for unquoted yes/no options; whitespace-only summaries were accepted. Recorded: the semver limit for record patterns (DECISIONS). Left: the RuleEngine fallback to the raw document type id is unreachable after loader validation (no test).
- Evidence: `mvn -q clean test`, exit 0: 325 tests (cli 79, core 182, plugin-api 18, testkit 11, daycare 30, stub 5), 0 failures. New: `RequirementsLoaderTest` (form parsed, defaults, 7 error paths, yes/no hint), `FindingSummariesTest` (3), `ReviewerFindingRulesTest.aFindingWithoutSummaryIsRejected` and `aBlankSummaryIsRejected`, `ReportSchemaTest.aFindingWithoutSummaryFailsTheSchema` and `aFindingWithoutSummaryFromAnOlderReportStillLoads`; summary assertions added to `PresenceCheckTest`, form assertions to both plugin tests.
- Next: M1-3, the web backend (Spring Boot, REST API shaped to the other session's `frontend/src/api/types.ts`).

### 2026-12-02 — M1-1 module restructure (reopened M1, sub-slice 1)
- Done (branch `m1-v02`, worktree `.worktrees/m1`; the plan had a staff-engineer review by a subagent first):
  - `enrollcheck-bom` (no parent) sets every module and library version; the parent imports it.
  - `enrollcheck-plugin-api` 1.0.0: `core.spi` → `org.enrollcheck.api`, Document/Page/Evidence/FindingType/Packet → `org.enrollcheck.api.model`, RequirementsLoader → `org.enrollcheck.api.internal`, RequirementsException → `org.enrollcheck.api`. ServiceLoader files renamed.
  - `enrollcheck-plugin-testkit` (depends on api and core, owner decision): `PluginTestKit` (discover, loadPacket, runRules, ruleFindings, reviewOffline), its own result types, `PluginBoundaryRules` (no core in plugin main or test classes; no testkit in main classes) and `PluginExtraction` (no parent pom, no path out of the module).
  - `enrollcheck-app` → `enrollcheck-cli` (package `org.enrollcheck.cli`). `OfflineLlmClient` → `core.llm`.
  - Plugin poms have no parent (PX-03); samples moved into the plugins; plugin docs give plugin-relative paths. `DaycareRetrievalIT` moved to the CLI module.
  - Plugin tests use only the testkit. Each plugin's `PluginBoundaryTest` now runs the stricter testkit rule. Its self-tests (each rule catches a planted violator; `check()` on a real package) are in `PluginTestKitTest`, because plugin test classes no longer import core and so can't be the violation.
  - The deny-list also scans `enrollcheck-plugin-api/src/main`. `ApiVersionTest` checks that the api pom and the BOM agree.
  - CI: a CLI smoke run of the packaged jar, and a `plugin-standalone` job that builds each plugin from a copy outside the repo.
- Spec review (spec-reviewer subagent): 5 findings, all handled. The shaded jar's main class still pointed at `org.enrollcheck.app` (fixed, now in the CI smoke step). Plugin docs used repo-root paths (fixed, and `PluginExtraction` now catches them). `MAIN_NOT_TESTKIT` and `check()` had no self-test (added). Nothing checked the api version (added). The testkit has no scriptable fake LLM yet (deferred, DECISIONS).
- Evidence:
  - `mvn -q clean test`, exit 0: 314 tests (cli 79, core 171, plugin-api 18, testkit 11, daycare 30, stub 5), 0 failures.
  - `env -u ANTHROPIC_API_KEY mvn -q clean verify -Pintegration`, exit 0: Neo4jKnowledgeStoreIT 9/9, DaycareRetrievalIT 4/4 (now in cli), AnthropicLlmClientIT skipped.
  - Standalone: `mvn install -DskipTests -pl enrollcheck-bom,enrollcheck-plugin-api,enrollcheck-plugin-testkit -am`, then each plugin copied to a temp folder: `mvn -q test` exit 0, 35 tests.
  - `java -jar enrollcheck-cli/target/enrollcheck.jar review plugin-stub/samples/missing-address --llm fake --approver auto_reject --out <tmp>`: report, trajectory and report page written; the reminder was rejected by policy.
- Left: AuditRows/StatusMapping stay in the CLI until reopened M3. Another session is building `frontend/` (React, mock data) and restyling report.html in the main checkout; this branch leaves both alone and will need a merge with them.
- Next: M1-2, the SPI additions (displayName, applicantFields, Finding summary).

### 2026-12-02 — Spec v0.2 adopted (docs only)
- Done (branch `spec-v0.2`, from `report-html` while PR #7 is open):
  - docs/SPEC.md replaced with v0.2. Amendments: NFR-07 keeps the pinned model and effort wording; the spec stays at docs/SPEC.md; M4's portability check compares against `m4-baseline`.
  - docs/DECISIONS.md: D6, D7 and D13–D15 settled. A new "SPEC v0.2 adoption" table covers FR-11, the milestones, the restructure timing, the portability baseline, NFR-07 and the spec location. Superseded rows are marked.
  - WORKFLOW.md, CLAUDE.md, the spec-reviewer agent and the plan-slice and finish-slice skills now use M1–M5 and the v0.2 section numbers. CLAUDE.md gains the plugin-extraction block.
- Owner answers: FR-11 follows v0.2 (rules become Reviewer tools); M1–M3 are reopened; the module restructure comes before M4 and the baseline moves to `m4-baseline`; D13 (a) Spring Boot with React; D15 (b) local accounts.
- Gap list and slice order (each slice gets its own `/plan-slice`):
  - M1 reopened:
    - (a) Module restructure. Add enrollcheck-bom. Move `core.spi` and its model types into enrollcheck-plugin-api. Create enrollcheck-plugin-testkit (fake LLM, loader, run-one-packet harness). Split enrollcheck-app into enrollcheck-cli and enrollcheck-web. Plugin poms take versions from the BOM. An ArchUnit test enforces PX-01.
    - (b) SPI additions: displayName, applicantFields and document type labels; Packet status; the Finding plain-language summary (FR-10).
    - (c) Web thin slice. Spring Boot hosts the ActorSystem and the singleton. Add GET /api/plugins and POST/GET /api/packets. Frontend in Vite, React and TS, with Tailwind built from DESIGN.md tokens and built by Maven. Extend the deny-list check to the frontend. Add Node to CI.
  - M2 reopened: FR-11 rules as Reviewer tools; daycare applicantFields; New packet and Packet review screens (UI-01..06, SSE progress); re-run configs 1–2 for real (needs a budget approval).
  - M3 reopened: ApprovalDecision with its user (FR-16); persistence, restart and rerun (FR-25, FR-26); local accounts (UI-13); Approvals, Audit log and Outbox screens (UI-08..10, reusing `AuditRows` and `StatusMapping`); re-run config 3; tag `m4-baseline`.
  - M4: settle D12, then build onboarding-ma. M5: polish, staff guide, usability check, demo.
- Risk: a lot of scope is reopened, the deadline is 2026-12-15 (D1), and three real eval re-runs cost money. The v0.2 cut order applies. Milestone dates are still to be set.
- Evidence: docs-only diff (see the commit). The stale-reference grep is clean outside the history entries.
- Next: merge PR #7 and this branch; set the milestone dates; `/plan-slice M1` for the restructure (staff-engineer review in a second session, because it moves the plugin boundary).

### 2026-12-03 — report.html slice (D6): finish-slice, ticked
- Plan approved by the owner, with Q1–Q5 as recommended: plugin badge shows the plugin ID (no SPI change); IBM Plex woff2 vendored and embedded; DESIGN.md pattern j for masking in a static page; a new `report` command plus a page from every `review`; the done criteria below.
- Done criteria for this slice (owner, Q5; SPEC section 11 has none for it): the page is built from report.json and the trajectory; statuses follow DESIGN.md pattern i; untrusted text is escaped; only DESIGN.md color tokens; skip link, landmarks, one `h1`, ARIA tabs; citations open the plugin's passage; FAILED and BUDGET_EXCEEDED reports show partial results; a missing or cut-off trajectory still gives a page; same inputs, same bytes; `report` and `review` write the page.
- Done (branch `report-html`):
  - **No core change**: everything is in enrollcheck-app, so M4's portability baseline (`m3-done`) is untouched. `git diff --stat m3-done -- enrollcheck-core` is empty. No actor or protocol changes: the page is rendered after the session's reply, on the CLI thread.
  - `app/html`: `ReportHtml` (a pure function), `StatusMapping` (pattern i), `AuditRows` (pattern e labels for every EventType), `Html` (escaping), `Icons`, `ReportHtmlWriter`. Resources `report/`: `report.css` (colors only as DESIGN.md tokens), `report.js` (tabs, side panel with focus return, Esc and a modal trap below 1312px, per-item reveal with a 60 s re-hide, sort toggle, copy), IBM Plex Sans 1.1.0 400/600 and Plex Mono 2.5.0 400 (Latin1 woff2, OFL), Lucide 1.70.0 icons (ISC).
  - `enrollcheck report <report.json | folder>... [--out] [--zone]`. `review` also writes the page and prints "Report page: …"; a page failure is printed and never changes the exit code.
  - Pages go to `report-html/` beside `reports/` and `trajectories/` (git-ignored, NFR-08). This differs from the plan's "next to the report": `ReviewCommandTest.onlyReport()` expects exactly one file in `reports/`.
  - DESIGN.md: new pattern j (static report). `npx @google/design.md lint DESIGN.md`: 0 errors, 28 warnings, the same as before the change.
- Spec review (spec-reviewer subagent on the uncommitted diff): core unchanged, no test weakened, every untrusted string escaped, quotes and page text only behind a reveal, the page can't change `review`'s exit code. 10 findings, all fixed:
  - A FAILED or BUDGET_EXCEEDED review with no finding showed a green "Complete" (header and documents). Now a neutral "Not checked" tag (`circle-dashed`); added to DESIGN.md pattern j. Test: `ReportHtmlTest.aStoppedReviewIsNeverComplete`, plus `StatusMappingTest.overallStatusIsTheMostSevere` for every SessionStatus.
  - A trajectory cut inside a multi-byte UTF-8 character made `readAllLines` throw, so no page. It now decodes with replacement and skips bad lines; a line without `eventType` or `timestamp` is skipped too (it threw an NPE while rendering). Tests: `ReportCommandTest.aTrajectoryCutInsideAMultiByteCharacterStillGivesAPage`, `aLineWithoutAnEventTypeIsLeftOut`.
  - The citation link and panel title used the finding's (LLM-written) section label; they now use the plugin passage's. Test: `ReportHtmlTest.theSectionLabelComesFromThePluginNotTheFinding`.
  - Element ids and fragment links were built from document and action ids (collisions such as `a` and `a-h`, broken links on spaces or `#`); now from positions. Tests: `elementIdsDontCollide`, `escapesHostileIdsInPayloadsAndActions` (hostile ids in PACKET_LOADED, VERDICT, FINDING_PROPOSED, TOOL_CALL and actions).
  - "Same bytes" is now proven across two `report` runs from files: `ReportCommandTest.twoRunsOverTheSameFilesGiveIdenticalBytes`.
  - Side panel: role, `aria-modal`, scrim and an `inert` background now follow the width after a resize (`matchMedia` change), not only at open.
  - Actions show when they were decided (pattern d), from the APPROVAL_DECIDED or ESCALATED event: `decidedActionsShowWhenTheyWereDecided`.
  - The page header's technical details (which can hold the error text) close after 60 s like the audit trail's. `evidenceQuotesAreHiddenByDefault` (new in this slice) now counts 10 + 1 such blocks.
  - `report` with two reports of the same session no longer overwrites the first page silently; it skips it and exits 2: `aSecondReportForTheSameSessionIsNotOverwritten`.
- Evidence:
  - `mvn -q test`, exit 0: 301 tests (core 187, plugin-stub 5, plugin-daycare-ma 30, app 79), 0 failures, 0 errors. Integration tests not run: the slice touches neither Neo4j nor the Claude API.
  - New: `ReportHtmlTest` (20), `StatusMappingTest` (4, reads the pattern i tables and the status order from DESIGN.md), `ReportCssTokensTest` (2), `ReportCommandTest` (10), `ReviewCommandTest.aReportPageFailureDoesNotChangeTheResult`, plus page assertions added to `missingDocumentIsFoundAndTheReminderApprovedAtTheConsole` (no assertion changed).
  - `java -jar enrollcheck-app/target/enrollcheck.jar report eval/results/daycare-ma-claude-20261203-004200/predictions/reports --out <tmp> --zone America/New_York`: exit 0, 60 pages, each trajectory found, none unsupported, 9.7 MB in total (about 160–190 KB per page).
  - `echo approve | java -jar enrollcheck-app/target/enrollcheck.jar review samples/daycare/missing-exam --llm fake --out <tmp>`: prints "Report page: <tmp>/report-html/<id>.html"; the Actions tab shows "Approved, saved to outbox" and the draft.
  - Headless Chrome screenshots of the issues, actions, audit trail and side panel at 1400–1500 px, and of the stacked layout at 600 px (no horizontal scroll).
- Left / known issues:
  - Not checked by hand yet: keyboard-only use, 200% zoom, `prefers-reduced-motion` and touch sizes in a real browser (owner). The JS (tabs, panel focus, reveal timer) has no automated test; only its markup is tested.
  - Pattern c's "Open full regulation" link and the regulation's version or date are missing: `Passage` has no fields for them (a core change).
  - Audit-trail filters (event type, actor, time) are left for after M4; only the sort toggle is in.
  - The plugin badge shows `daycare-ma` until the SPI has a display name.
  - Finding descriptions are the rule engine's machine-style text ("Document d2 certificationDate … is past its validity"). Plain-language copy (pattern h) would need a core change, so it waits.
  - NFR-03 (seq numbers per finding) is still open, so findings don't link to their audit rows.
  - Below 1056 px the document list stacks above the findings rather than becoming the "Documents" dropdown DESIGN.md describes for tablet.
- Tried but didn't work: a first draft asserted `doesNotContain("tag-success")` for stopped reviews; the class name is in the embedded CSS, so the assertion now targets the status-tag element.
- Owner, 2026-12-03: slice ticked, committed and pushed on `report-html`. The hand check in a browser (keyboard, 200% zoom, reduced motion, touch) is not recorded as done; it stays a known issue.
- Next: PR `report-html` to main; then `/plan-slice M4` (staff-engineer review of the plan in a second session; D12 before OB-04).

### 2026-12-03 — Real Claude eval of configs 1 to 3 (daycare-ma, test split)
- The owner approved a $5 budget. All three configs on all 25 packets were estimated at $5 to $8, so the run covered the 20-packet test split (the headline, D2). The dev split's configs 1 and 2 already have a real run (2026-12-02, run 4); its config 3 was not run.
- Command: `java -jar enrollcheck-app/target/enrollcheck.jar eval plugin-daycare-ma/testset --configs 1,2,3 --split test --llm claude --allow-spend --max-run-cost 5`, with the key loaded from `.env` into the process environment (never printed). Exit 0.
- Committed: `eval/results/daycare-ma-claude-20261203-004200/`. Cost $3.93; ledger total $5.37 (git-ignored `eval/spend.json`).
- All 60 sessions COMPLETED, none skipped. Unapproved executions: 0 in 60 trajectories.
- Results (test split, 20 packets, 18 expected issues; `claude-opus-5-5`, effort medium):

  | Config | Reported | Matched | Precision | Recall | Unsupported | Mean time | Tokens/packet | Cost | Unverified |
  |---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
  | 1 · LLM only | 15 | 14 | 0.93 | 0.78 | 0.00 | 5.2 s | 3.0k | $0.43 | n/a |
  | 2 · LLM + RAG + graph | 19 | 16 | 0.84 | 0.89 | 0.00 | 16.5 s | 10.4k | $1.54 | n/a |
  | 3 · Full system | 16 | 14 | 0.88 | 0.78 | 0.00 | 20.1 s | 14.3k | $1.97 | 3 |

- What the Judge did (the 3 UNVERIFIED findings):
  - dc-h03 DC-02 MISSING (rule): rejected correctly. The exam form is declared as an enrollment agreement; the Judge recognised it as the physical exam. This removes config 2's false positive.
  - dc-g20 and dc-g03 DC-01 EXPIRED (rule, 12-month immunization expiry): the Judge rejected both because the cited passages (606 CMR 7.04(7)(a)13.a, (b)1) set no 12-month expiry for an immunization certificate, only for the physical exam. The labels follow D11, so they count as misses. The Judge's reading is defensible; this is an owner question about D11, not a code bug.
  - Configs 2 and 3 keep INCONSISTENT at 3 of 5 matched; the Judge verified the two unlabeled INCONSISTENT findings.
- Evidence for the milestone criteria:
  - M2 "configs 1 and 2 run on the full daycare test set": done with real Claude across two runs (dev split 2026-12-02, test split here), plus the offline runs.
  - M3 "all three configs run on daycare-ma": done with real Claude on the test split, plus the offline runs on all 25 packets.
- Open owner question: keep the D11 12-month immunization expiry (then strengthen its citation), or drop it (then relabel DC-01 EXPIRED in the generator and test set)? The owner chose to decide later (DECISIONS D11).
- Owner, 2026-12-03: M2 and M3 ticked. Local tags: `m2-done` on `cbe3ec9` (the M2 merge to main), `m3-done` on the commit with this entry. Not pushed.
- Next: PR `m3-judge-approval` to main; then `/plan-slice` for the report.html slice (D6) or M4.

### 2026-12-02 — M3 Judge and approval: finish-slice (milestone not yet ticked)
- Done (branch `m3-judge-approval`, 6 sub-slices plus two review rounds; entries below):
  - Code pre-check (`CitationCheck`) and the real Judge, one batched Claude call per round (FR-12, FR-13).
  - Revision loop, at most 2 rounds; UNVERIFIED after the cap; withdrawals end REJECTED (FR-14).
  - ApprovalActor reminders and escalation; requests keyed per requester (FR-17).
  - Outbox executor and `ApprovalAudit` (FR-18, NFR-01).
  - Eval runs config 3, with unverified counts and an audit of every trajectory.
  - Supervisor as a cluster singleton (D8).
  - Second spec review (after the fixes): all six fixes confirmed. Fixed now:
    - an execution still queued when its deadline passes never starts, so no unrecorded outbox file;
    - `review`'s wait covers `timeouts.execution`.
  - Tests added in that round:
    - `ReviewSupervisorTest.warnsWhenTheApprovalBackstopComesBeforeEscalation` (the check is now `ReviewSupervisor.backstopWarning`);
    - `EvalCommandTest.theAuditCountsAnUnapprovedExecutionInAnyTrajectory`;
    - `run.json` checks (`auditedTrajectories`, `unapprovedExecutions`, `judgeModel`) in the three-config test.
- Acceptance criteria (SPEC section 11, M3):
  - All three configs run on daycare-ma:
    - offline only (the `truth` and `fake` clients, all 25 packets): `eval/results/daycare-ma-truth-20261202-182617/`, `eval/results/daycare-ma-fake-20261202-182620/`;
    - test: `EvalCommandTest.threeConfigsRunOnTheDaycareSetWithTheTruthClient`.
    - The real Claude run of configs 1 to 3 has not been made (needs the owner's budget). Under the agreement it decides when M2 and M3 are ticked.
  - The approval timer test passes: `ApprovalTimersTest` (5 tests, ManualTime), `SessionApprovalTest.escalatedActionIsNeverExecuted`.
  - No trajectory shows an unapproved execution:
    - `ApprovalAudit` in every session test that executes;
    - `ApprovalAuditTest` (5) and `EvalCommandTest.theAuditCountsAnUnapprovedExecutionInAnyTrajectory`;
    - both offline evals: 0 in 75 trajectories.
    - The demo's interactive `review` trajectories: the smoke runs in M3-4 and M3-6 had APPROVAL_DECIDED before ACTION_EXECUTED.
- Evidence:
  - `mvn -q test`, exit 0: 264 tests (core 187, plugin-stub 5, plugin-daycare-ma 30, app 42), 0 failures, 0 errors.
  - `env -u ANTHROPIC_API_KEY mvn -q verify -Pintegration`, exit 0: Neo4jKnowledgeStoreIT 9/9, DaycareRetrievalIT 4/4, AnthropicLlmClientIT skipped (no key, no spend).
  - Domain deny-list grep on `enrollcheck-core/src/main`: no matches.
  - CI green on every pushed M3 commit, the last being `d6d9b20`.
- Left / known issues:
  - The real Claude three-config eval (estimate $5 to $8, under the $15 run cap). Then tick M2 and M3 and tag `m2-done`, `m3-done`.
  - Before that run: the per-session cost cap can be passed by one call (known since M2).
  - A Judge failure in round 1 or later leaves revised findings PROPOSED with no final verdict in the FAILED report. This is the same as a failure in round 0 (no verdict reached), and by design.
  - The eval audit counts a trajectory it can't parse (for example a last line cut off at shutdown) as one violation, and `--out` into an old folder audits its older trajectories too. Both err on the safe side.
  - An outbox write that was already running when its deadline passed can still finish without an ACTION_EXECUTED event (the action was approved; the ERROR says the file may appear).
  - Known since the first review: the late approval vs backstop trail race, and the test-only `Cancel(actionId, reason)`.
  - FR-19 draft editing, NFR-03 seq numbers per finding, README concept map: later slices.
- Tried but didn't work:
  - ManualTime advanced by 30s in one step skipped the escalation: the single timer starts only when the second reminder is processed, so the test steps 10s at a time.
  - A Judge test meant to exercise the semantic "no verdict for" check used an id outside the enum; the schema rejected it first, so the test now leaves out a valid id.
  - LoggingTestKit for the backstop warning would need the capturing appender in `logback-test.xml` for every test; the check is a pure function instead.
- Next:
  - owner: review this entry, commit, open the PR `m3-judge-approval` to main;
  - then approve the budget for the real three-config daycare eval;
  - then `/plan-slice` for the report.html slice (D6) or M4.

### 2026-12-02 — M3 spec review and fixes
- Spec review (spec-reviewer subagent, `git diff main...m3-judge-approval`): no path executes an action without an APPROVED decision; no blocking calls in actor code; no domain words in core; no test deleted or weakened. 9 findings. Fixed:
  - FR-13/FR-14: a finding the Judge rejected whose revision never came back (cap, timeout or failure mid-loop) stayed REJECTED with no final VERDICT, like a withdrawal. The session now closes it as UNVERIFIED ("not revised: the session stopped at ...") with a final VERDICT `by: session`.
  - FR-14 and the rule-finding decision are now enforced by the session too, whatever Judge is plugged in: only LLM findings before the last round go back to the Reviewer; any other rejection becomes UNVERIFIED with a final VERDICT `by: session-policy`.
  - FR-12: a blank quote no longer passes the pre-check (it matched every page).
  - FR-17: the supervisor warns at start when `timeouts.approval` is not later than the escalation time.
  - NFR-01 in eval: the audit now reads every trajectory file the run wrote (sessions without a reply included); summary.md says "0 in 75 trajectories".
  - NFR-07: the Judge's model is logged at SESSION_STARTED and named in summary.md and run.json when it differs from the Reviewer's.
  - FR-23: the executing phase has a deadline (`timeouts.execution = 30s`); on timeout ERROR, the action stays APPROVED.
  - New tests: `CitationCheckTest.aBlankQuoteFails`; `RevisionLoopTest.reviseThatNeverAnswersFailsAndTheFindingGoesToTheHuman`, `aFabricatedRevisionIsRejectedByCodeUntilItIsUnverified`, `theSessionEnforcesTheCapWhateverTheJudge`, plus status and final-verdict checks added to `capHitDuringRevisionEndsBudgetExceeded`; `ApprovalTimersTest.withNoRemindersItEscalatesOnTheSingleTimer`; `SessionExecutionTest.anExecutorThatNeverFinishesDoesNotHangTheSession`.
- Left as known issues:
  - A late approval that reaches ApprovalActor just before the session's backstop Cancel is logged as APPROVAL_DECIDED APPROVED, while the session has already moved on and reports PENDING_APPROVAL. Nothing executes (safe), but the trail looks inconsistent. With the defaults, escalation (15m) always comes before the backstop (30m), and a misconfiguration now logs a warning.
  - `ApprovalActor.Cancel(actionId, reason)` without a requester cancels that id for every session; it is documented as test-only and no production code uses it.
- Evidence:
  - `mvn -q test`, exit 0: 262 tests (core 186, plugin-stub 5, plugin-daycare-ma 30, app 41), 0 failures.
  - Offline evals of configs 1 to 3 on all 25 daycare packets, rerun with the fixes; they replace the M3-5 runs: `eval/results/daycare-ma-truth-20261202-182617/` (configs 2 and 3: precision 0.94, recall 0.89, unsupported 0.00; config 3 unverified 0) and `eval/results/daycare-ma-fake-20261202-182620/` (configs 2 and 3: precision 0.80, recall 0.22). Both: unapproved executions 0 in 75 trajectories.

### 2026-12-02 — M3-6 Supervisor as a cluster singleton (sub-slice 6 of 6, D8)
- Done:
  - `akka-cluster-typed_2.13` 2.6.21 (parent dependencyManagement and core).
  - Core `enrollcheck-cluster.conf` (provider cluster, artery 127.0.0.1 port 0, so parallel runs don't collide) and `actors/ReviewSystem`: starts the node, joins it to itself, and runs the ReviewSupervisor as a cluster singleton; `supervisor()` is the proxy. `-D` system properties still override.
  - `review` and `eval` ask the singleton proxy (AskPattern from outside); `review`'s wait now also covers the revision rounds.
- Evidence:
  - `mvn -q test`, exit 0: 256 tests (core 180, plugin-stub 5, plugin-daycare-ma 30, app 41), 0 failures. New `ReviewSystemTest.reviewsAPacketThroughTheSingletonProxy`: provider `cluster`, self member Up, ReviewDone COMPLETED through the proxy, no session left.
  - `echo approve | java -jar enrollcheck-app/target/enrollcheck.jar review samples/daycare/missing-exam --llm fake --out <tmp>`: COMPLETED, action EXECUTED to the outbox, about 3 s wall clock including cluster start.
  - `java -jar enrollcheck-app/target/enrollcheck.jar eval plugin-daycare-ma/testset --configs 3 --llm truth --out <tmp>`, exit 0: config 3 precision 0.94, recall 0.89, unapproved executions 0 (same as M3-5).
- Next: integration tests, spec review, `/finish-slice M3`.

### 2026-12-02 — M3-5 eval with config 3 (sub-slice 5 of 6)
- Done:
  - `eval --configs 1,2,3` runs config 3 through the code pre-check, the Judge with revision rounds, and approval (every action auto-rejected, FR-24). The ask wait now covers the revision rounds: retriever + reviewer x (2 + rounds) + judge x (rounds + 1) + 30s.
  - Each row records UNVERIFIED findings and the ApprovalAudit result of its trajectory (an unreadable trajectory counts as one violation). summary.md: an "Unverified" column (config 3), and "Unapproved executions (NFR-01, audit of every trajectory): N"; run.json: `unapprovedExecutions`. results.csv is unchanged.
  - The offline notes in summary.md now say what config 3 measures with the offline clients.
- Evidence:
  - `mvn -q test`, exit 0: 255 tests (core 179, plugin-stub 5, plugin-daycare-ma 30, app 41), 0 failures. New `EvalCommandTest.threeConfigsRunOnTheDaycareSetWithTheTruthClient`: 15 rows, every config 3 row COMPLETED, the config 3 headline row, "Unapproved executions ... 0", Judge VERDICTs in the 3 config 3 sessions that had findings, and no outbox.
  - `java -jar enrollcheck-app/target/enrollcheck.jar eval plugin-daycare-ma/testset --configs 1,2,3 --llm truth`, exit 0. Committed: `eval/results/daycare-ma-truth-20261202-181024/`. Test split, 20 packets: config 2 and config 3 both precision 0.94, recall 0.89, unsupported 0.00, config 3 unverified 0; config 1 reports nothing; unapproved executions 0.
  - Same with `--llm fake`, exit 0: `eval/results/daycare-ma-fake-20261202-181025/`. Configs 2 and 3: precision 0.80, recall 0.22; unapproved executions 0.
  - Offline, config 3 equals config 2: the offline Judges verify everything that passes the pre-check, and every rule finding passes it. The difference the Judge makes is measured only in the real Claude run.
- Left: the real Claude run of configs 1 to 3 on all 25 packets, with the owner's budget approval.
- Next: M3-6, the cluster singleton (D8).

### 2026-12-02 — M3-4 outbox executor and approval audit (sub-slice 4 of 6)
- Done:
  - Core `action/ActionExecutor` and `OutboxExecutor` (FR-18): one text file per approved action, headers plus the draft, `CREATE_NEW` so nothing is overwritten; nothing is sent.
  - SessionActor `executing` phase: entered only from an APPROVED decision for that action (of a plugin-listed type); runs the executor on the blocking dispatcher; logs ACTION_EXECUTED with the outbox path and sets EXECUTED. An executor error logs ERROR and leaves the action APPROVED.
  - `Action.outboxFile` (report schema updated); `SessionDeps.executor` (default: outbox under `output-dir`).
  - Core `report/ApprovalAudit` (NFR-01): every ACTION_EXECUTED needs an earlier APPROVED APPROVAL_DECIDED for the same action, and only one execution per approval.
  - MarkdownSummary: UNVERIFIED findings show "Needs review" with the Judge's reason; executed actions show the outbox file.
  - Two existing assertions changed as approved in the plan, because an approved action now runs: `EndToEndReviewTest` (APPROVED to EXECUTED, plus the outbox file exists) and `ReviewCommandTest` ("reminder_email to applicant: EXECUTED").
- Evidence:
  - `mvn -q test`, exit 0: 254 tests (core 179, plugin-stub 5, plugin-daycare-ma 30, app 40), 0 failures. New: `OutboxExecutorTest` (2), `ApprovalAuditTest` (5), `SessionExecutionTest` (4: approve gives one file and one ACTION_EXECUTED after APPROVAL_DECIDED and a clean audit; reject and approver error write nothing; executor failure leaves APPROVED with an ERROR). `SessionApprovalTest` now also checks an empty outbox and a clean audit.
  - `echo approve | java -jar enrollcheck-app/target/enrollcheck.jar review samples/daycare/missing-exam --llm fake --out <tmp>`: `reminder_email to parent: EXECUTED by dbaa, saved to <tmp>/outbox/<session>-a1.txt (not sent)`; one outbox file; trajectory APPROVAL_DECIDED then ACTION_EXECUTED.
- Next: M3-5, eval with config 3.

### 2026-12-02 — M3-3 approval reminders and escalation (sub-slice 3 of 6)
- Done:
  - ApprovalActor (FR-17): a pending request gets a REMINDER at a fixed delay; after `approval.max-reminders` a single timer escalates it: ESCALATED event, reply outcome ESCALATED (`timer:escalation`), never approved. A decision cancels both timers; a decision after escalation or cancel is logged as ignored.
  - Bug fixed on the way: ApprovalActor serves every session but keyed pending requests by actionId alone, and every session's first action is `a1`. With concurrent sessions (eval config 3 runs 4 at once) one request could overwrite another, and its session would wait for the 30m backstop. Requests are now keyed by requester and actionId; `Cancel` names its requester.
  - `ApprovalTiming` (`approval.remind-every`, `max-reminders`, `escalate-after`; defaults 5m, 2, 5m); `Approver.remind` / `escalated` default no-op notices; `ConsoleApprover` prints them on its own thread, and a question whose action escalated stops at the next line of input.
  - SessionActor maps ESCALATED to `ActionStatus.ESCALATED`; its `timeouts.approval` timer stays as the backstop.
  - EventType: REMINDER, ESCALATED.
- Evidence:
  - `mvn -q test`, exit 0: 243 tests (core 168, plugin-stub 5, plugin-daycare-ma 30, app 40), 0 failures. `ApprovalTimersTest` and `SessionApprovalTest` ran 3 more times in a row, all green.
  - `ApprovalTimersTest` (ManualTime): silent approver gives REMINDER 1, REMINDER 2, ESCALATED and nothing after; a decision after one reminder stops the timers; a late approval after escalation is ignored; two requesters with the same actionId get their own decisions.
  - `SessionApprovalTest.escalatedActionIsNeverExecuted`: action ESCALATED, trajectory APPROVAL_REQUESTED, REMINDER x2, ESCALATED, no APPROVAL_DECIDED or ACTION_EXECUTED.
  - `sleep 6 | java -Denrollcheck.approval.remind-every=1s -Denrollcheck.approval.escalate-after=1s -jar enrollcheck-app/target/enrollcheck.jar review samples/daycare/missing-exam --llm fake --out <tmp>`: two reminder notices, the escalation notice, `reminder_email to parent: ESCALATED by timer:escalation`; trajectory APPROVAL_REQUESTED, REMINDER, REMINDER, ESCALATED.
- Next: M3-4, the outbox executor and the approval audit.

### 2026-12-02 — M3-2 revision loop (sub-slice 2 of 6)
- Done:
  - Reviewer `Revise` request (`Purpose.REVIEWER_REVISE`): the rejected findings with the Judge's reasons, regulation search and graph tools, and `submit_revisions` (one entry per rejected id: `revise` with the corrected finding, or `withdraw`). Same id and requirement after a revision; one corrective retry, caps and supervision as for the other Reviewer requests.
  - SessionActor: `judging(round)` and `revising(round)` replace the single judging step. Findings the Judge leaves REJECTED (LLM findings before the last round) go back to the Reviewer; only revised findings are judged again; after `judge.max-revise-rounds` (2) a rejection is UNVERIFIED. A withdrawal is logged as the finding's final VERDICT (`by: reviewer-withdrawal`). `counts` gains `rejected`. Failed or timed-out steps are `revision (round n)` / `judge (round n)` and end FAILED or BUDGET_EXCEEDED.
  - Test fixture `ReviewerScripts.happyPath` now answers a revise request by withdrawing every rejected finding (a Reviewer that agrees with the Judge). Without it, `SessionEdgeCasesTest.actionsUseOnlyVerifiedFindings`, whose stub Judge returns REJECTED, failed: REJECTED now means "send back to the Reviewer". The test file is unchanged and passes, now through withdrawal.
- Evidence:
  - `mvn -q test`, exit 0: 238 tests (core 163, plugin-stub 5, plugin-daycare-ma 30, app 40), 0 failures.
  - New `RevisionLoopTest` (6): revised in round 1 and VERIFIED (only the revised finding judged again); still rejected after 2 rounds gives UNVERIFIED with 2 revise and 3 Judge calls, reported and excluded from the action; withdrawn ends REJECTED; a rejected rule finding is UNVERIFIED with no revision; an invalid revision gets one correction; a cap hit before the revision gives BUDGET_EXCEEDED. Each test checks exactly one final VERDICT per finding (FR-13).
- Next: M3-3, approval timers.

### 2026-12-02 — M3-1 code pre-check and the real Judge (sub-slice 1 of 6)
- Done:
  - Branch `m3-judge-approval`. Plan approved by the owner (six sub-slices; choices in DECISIONS "M3 choices").
  - Core `verify/CitationCheck` (FR-12, NFR-02): citations resolve (rule checks the requirement, chunk in the corpus); quotes on their cited page; blank-field pointers only for UNSIGNED. The app's `SupportChecker` now delegates to it, so the pre-check and the eval metric are one rule.
  - `JudgeActor` (real): pre-check first (a failing finding is REJECTED `by: code` with no LLM call), then one `submit_verdicts` call per round for the rest, one corrective retry, caps checked before each call, restart-with-backoff supervision. Status policy: VERIFIED; REJECTED becomes UNVERIFIED for rule findings or in the last round; one VERDICT event per finding per round with `round`, `by` and `final`. The M1 stub stays for tests.
  - `SessionDeps`: a separate `judgeLlm`; the judge is a `JudgeActor.Factory`; the 5-arg constructor now gives the real supervised Judge (used by the CLI and eval). Tests that pass `JudgeActor::stub` are unchanged.
  - Config: `judge.model`, `judge.max-revise-rounds = 2`, `timeouts.judge` 600s.
  - The offline `fake` and `truth` clients answer `submit_verdicts` by verifying every finding that passed the pre-check.
  - M3-1 runs one round with `lastRound = true`; the revision loop is M3-2.
- Evidence:
  - `mvn -q test`, exit 0: 232 tests (core 157, plugin-stub 5, plugin-daycare-ma 30, app 40), 0 failures. New: `CitationCheckTest` (7), `JudgeActorTest` (6), `JudgeSupervisionTest` (1), `SessionJudgeTest` (3: verdicts reach the report and usage; a Judge that never answers gives FAILED with ERROR and no actions; a Judge LLM failure gives FAILED).
  - `echo approve | java -jar enrollcheck-app/target/enrollcheck.jar review samples/daycare/missing-exam --llm fake --out <tmp>`: COMPLETED, 3 LLM calls (extract, propose, judge); MISSING DC-02 VERIFIED with VERDICT `{by: judge, round: 0, final: true}`.
- Next: M3-2, the revision loop.

### 2026-12-02 — First real Claude runs (dev split) and what they found
- Owner asked for a real run. I ran `eval plugin-daycare-ma/testset --configs 1,2 --split dev --llm claude --allow-spend --max-run-cost 3` with the key loaded from `.env` into the process environment (never printed). Ledger total after all runs: $0.96 (git-ignored `eval/spend.json`).
- Run 1: 5 of 10 sessions SKIPPED by the spend guard although only about $0.22 had been spent. The guard stopped for good the first time "one more could pass the cap" held. Fixed: it now waits for in-flight sessions to report their real cost and stops only when nothing is in flight and one more session could pass the cap (`EvalCommandTest.withSeveralInFlightTheGuardWaitsForRealCostsInsteadOfStoppingForGood`).
- Run 2 (all 10 completed, $0.52): config 1 precision 0.67, recall 0.67; config 2 precision 0.75, recall 1.00. The two mismatches were real problems on our side:
  - Config 1 found "no immunization dates" on d2 (dc-g11), but the Reviewer replaced every LLM MISSING evidence with the packet's document list, so the label pinned to d2 could not match. Fixed: a MISSING finding keeps its quotes, and gets the document list only when it has none.
  - Config 2 found that dc-g07's immunization certificate was dated before the doses it lists. That was true: the generator could place the MMR dose (birth + 1 year) after the certification date for young children. Fixed: children are 3 to 4.6 years old, so every dose precedes any certification date. `TestSetTest.immunizationDatesAreInOrder` guards it. The test set was regenerated (same defect assignment and labels). `make_hand_cases.py` now reads names and dates from dc-g01's truth.json instead of hard-coded strings. The offline results were rerun with the same metrics (truth: config 2 precision 0.94, recall 0.89).
- Run 3, on the fixed data ($0.22): config 1 matched 3 of 3 expected issues with no extra findings (precision 1.00, recall 1.00). Config 2 stopped after 1 packet: from then on every call returned HTTP 400 "Your credit balance is too low to access the Anthropic API". The sessions ended FAILED with that cause; nothing hung or retried (400 is not retried). The partial run is kept locally only.
- Run 4, after the owner topped up the account ($0.48, `eval/results/daycare-ma-claude-20261202-172401/`). All 10 sessions completed, no errors:
  - config 1: precision 1.00, recall 1.00, unsupported rate 0.00, 5.1 s and about 3.1k tokens per packet;
  - config 2: precision 1.00, recall 1.00, unsupported rate 0.00, 16.5 s and about 10k tokens per packet.
  - Dev split only (5 packets, 3 expected issues), so it is a pipeline check, not a headline result.
- Real spend to date: $1.45.
- Next: the full eval (all 25 packets, configs 1 to 3) after M3, as agreed.

### 2026-12-02 — M2 spec review and fixes
- Spec review (spec-reviewer subagent, `git diff main...m2-daycare`): no CLAUDE.md architecture violations; 14 findings. Fixed:
  - Spend accounting (paid path): a row's cost and tokens are now the larger of the report's usage and the trajectory's LLM_RESPONSE events, so calls of a step that later timed out still count. The ledger is written in a `finally`, so a run that throws or stops early still records its spend.
  - `SupportChecker`: a blank-field pointer without a quote supports only UNSIGNED; an EXPIRED, LATE or INCONSISTENT finding without a quote is unsupported (NFR-02).
  - `consistency`: in a date field, a value `DateValues` can't read is a note (INDETERMINATE), not a false INCONSISTENT.
  - `summary.md`: mean and max time and tokens per packet count only sessions that ran (not SKIPPED, REJECTED or NO_REPLY).
  - NFR-07: the config hash includes `--store`, and summary.md shows the store.
  - `Matcher`: maximum bipartite matching (augmenting paths); the score no longer depends on finding order.
  - KR-01 IT: re-ingest now compares the chunkId lists themselves (new read query `LIST_CHUNK_IDS`), including a split corpus.
  - `TruthLlmClient` reads every truth.json in its constructor; no file I/O on the Reviewer's thread (NFR-05).
  - Generator: `cleanShare: 0` no longer divides by zero. A packet missing from split.json is "unsplit" and never in the headline.
  - `--store neo4j` with Neo4j down exits 2 with a message and closes the driver.
- Left as known issues (logged, not fixed in M2):
  - The per-session cost cap is checked before each call, so one call can pass `caps.cost-usd`. The run guard counts in-flight sessions at that cap, so a run can pass its cap by at most one call per session. Revisit before the real eval.
  - KR-04 neighbors exist in both stores and are tested at the store level, but the Retriever does not attach them to hits yet (Should; on the cut list).
  - KR-02 "configurable embedding model": only MiniLM exists (D5). The model id is stored on every chunk but not checked against the query embedder.
  - Ingest is not one transaction. A failure mid-ingest leaves requirements without CITES until the next ingest; requirements, rules and types removed from the YAML are not deleted.
  - Vector search filters by plugin after a global top-N (candidates = max(50, 10k)). With a much larger second corpus (M4), a small plugin could get fewer than k hits. Check this when onboarding-ma is ingested.
- Evidence:
  - `mvn -q test`, exit 0: 211 tests (core 139, plugin-stub 5, plugin-daycare-ma 29, app 38), 0 failures.
  - `env -u ANTHROPIC_API_KEY mvn -q verify -Pintegration`, exit 0: Neo4jKnowledgeStoreIT 9/9, DaycareRetrievalIT 4/4, Claude IT skipped.
  - Offline evals rerun with the fixes: same metrics (truth: config 2 precision 0.94, recall 0.89 on the test split).

### 2026-12-02 — M2-5 eval harness, concurrency limit, summary.md (sub-slice 5 of 5)
- Done:
  - FR-07: `ReviewSupervisor` runs at most `enrollcheck.sessions.max-concurrent` (default 4) sessions; validated packets beyond that wait in order.
  - `enrollcheck eval <testset> --configs 1,2[,3] --llm truth|fake|claude [--store memory|neo4j] [--concurrency N]`. Every approval is auto-rejected (FR-24). It writes `results.csv` (one row per packet and config), `summary.md` and `run.json` to `eval/results/<run id>/`; reports and trajectories go to the git-ignored `predictions/`.
  - App `eval/`:
    - `TestSet` (packets, labels, dev/test split);
    - `Matcher` (requirementId + type, + documentId when labeled; each label and each finding at most once; pinned labels first);
    - `SupportChecker` (citations resolve to the plugin's rules and corpus; quotes on their page; blank-field pointers name a packet document);
    - `SummaryWriter` (headline on the test split, per-type table, dev split, mean and max time, tokens, cost, model, config hash for NFR-07);
    - `TruthLlmClient` (perfect extraction from truth.json, no findings).
  - Spend guard: `--llm claude` needs `--allow-spend`, refuses at the total cap, and stops before the run cap (unconfirmed caps $15 / $60, DECISIONS).
- Evidence:
  - `mvn -q test`, exit 0 (counts in the commit message), including:
    - `SupervisorConcurrencyTest`: 6 packets at a limit of 2; at most 2 in flight, all 6 completed;
    - `EvalCommandTest`: a truth run writes both files with the expected rows; claude without `--allow-spend`, or with a full ledger, exits 2; a priced fake stops after 3 packets at a $2.50 cap and records $1.80.
  - `java -jar enrollcheck-app/target/enrollcheck.jar eval plugin-daycare-ma/testset --configs 1,2 --llm truth`, exit 0. Committed: `eval/results/daycare-ma-truth-20261202-135946/`. Test split, 20 packets:
    - config 2: precision 0.94, recall 0.89, unsupported rate 0.00. The misses are the hard cases h03 (wrong declared type: a false DC-02 MISSING and a missed DC-04) and h04 (a contradiction only reading catches);
    - config 1: reports nothing (the truth client proposes no findings).
  - Same with `--llm fake`, exit 0: `eval/results/daycare-ma-fake-20261202-135946/`. Config 2 precision 0.80, recall 0.22: only presence checks fire without extraction.
  - Same truth run with `--store neo4j` on a throwaway Neo4j after `ingest daycare-ma`: identical metrics. 25 packets loaded into the graph (25 GRAPH_LOADED events); regulation chunks still 969 after the run (KR-05).
- Left / known issues:
  - The M2 criterion "configs 1 and 2 run on the full daycare test set and summary.md is produced" is met with the offline clients. The real Claude run waits for the owner's budget approval, so M2 stays unchecked and untagged.
  - Config 1's real-model numbers exist only after that run.
- Next: spec review of the M2 diff, PR `m2-daycare` → main; then the owner decides on the real eval budget.

### 2026-12-02 — M2-4 seeded test-set generator and 25 labeled daycare packets (sub-slice 4 of 5)
- Done:
  - `enrollcheck-app` `testset/TestSetGenerator` (domain-free) and the CLI `enrollcheck generate <generator.yaml> --out <dir> [--seed]`.
    - The YAML declares: value pools; dates relative to the asOfDate or to another value; document templates with `{{value}}`, `{{value|long}}` and `{{value|us}}`; the true fields per document; and defect ops (`dropDocument`, `setDate`, `blank`, `misspell`), each with the labels it causes.
    - Seeded and byte-reproducible. It writes `manifest.json`, the documents, `expected.json` and `truth.json` (true field values, verbatim from the page, outside the manifest).
  - `plugin-daycare-ma/testset/`: `generator.yaml` + 4 templates, 20 generated packets (`dc-g01`..`dc-g20`, seed 7374), 5 hand-written hard cases (`dc-h01`..`dc-h05`, built by `make_hand_cases.py`), `split.json` (5 dev / 20 test) and a README.
    - Hard cases: one date of birth in four formats (clean); a nickname on the exam form; an exam declared as the enrollment agreement while the agreement is missing; an exam text that describes an 8-year-old for a 3-year-old; dates exactly at and one day past the 12-month window.
  - Balance (D2): 6 of 25 packets clean (4 of 20 in test). MISSING, EXPIRED, UNSIGNED and INCONSISTENT each appear in at least 3 packets overall and in the test split. LATE has no daycare requirement; it comes with onboarding-ma.
- Evidence:
  - `mvn -q test`, exit 0: 191 tests (core 137, plugin-stub 5, plugin-daycare-ma 29, app 20), 0 failures.
  - `GeneratorDeterminismTest`: the same seed is byte-identical, the committed `dc-g*` packets equal a fresh run, and another seed differs.
  - `TestSetTest`: all 25 manifests load; labels name real requirements, types and documents; truth values are verbatim on their pages. With perfect extraction (truth.json), the rules find exactly the labeled issues of all 20 generated packets. The hard cases behave as documented: h01 clean, h02 caught, h03 reports DC-02 MISSING and misses DC-04 (declared type trusted), h04 missed (only reading catches it), h05 DC-01 EXPIRED.
- Left / known issues: the generator varies names, dates, contacts and providers, but every packet has the same four document layouts.
- Next: M2-5, the eval harness, the concurrency limit and summary.md.

### 2026-12-01 — M2-3 review configs, graph tools, Reviewer (sub-slice 3 of 5)
- Done:
  - `ReviewConfig { LLM_ONLY, GROUNDED, FULL }` (SPEC section 9), carried by `SubmitPacket` (FULL by default) and logged at SESSION_STARTED.
  - SessionActor, one path per config:
    - LLM_ONLY: one `baseline` phase;
    - GROUNDED: `loadingGraph` → retrieving → extracting → rules → proposing, then reporting with findings left PROPOSED and no actions;
    - FULL: as before (stub Judge until M3), now also loading the graph.
  - RetrieverActor: `LoadPacket` (logged as the new event type GRAPH_LOADED; it is a write, not a retrieval) and `GraphQuery` (RETRIEVAL with query name, params and row count). A failed load fails the session before any LLM call.
  - Reviewer:
    - `Baseline` request: submit_findings only; all five types; MISSING evidence is the packet's document list, and every other type needs a quote;
    - graph tools `missing_documents`, `requirements_for` and `citations_for` (requirementId limited to applicable requirements), with pluginId and packetId filled in by code (KR-07);
    - a slow or failed graph ask is an error tool result and the loop goes on;
    - citations are checked against the corpus in code instead of a schema enum (494 chunk ids would go into every request).
  - CLI `review --config llm_only|grounded|full --store memory|neo4j`. With neo4j, a corpus that was never ingested exits 2 with "Run `enrollcheck ingest <plugin>` first".
- Evidence:
  - `mvn -q test`, exit 0: 181 tests (core 137, plugin-stub 5, plugin-daycare-ma 24, app 15), 0 failures. M1's `SessionPhasesTest` passes unchanged.
  - `env -u ANTHROPIC_API_KEY mvn -q verify -Pintegration`, exit 0: `Neo4jKnowledgeStoreIT` 9/9, now including a whole GROUNDED review on Neo4j whose graph tools read real rows and which leaves the regulation chunk count unchanged (KR-05); `DaycareRetrievalIT` 4/4; Claude IT skipped.
  - Throwaway Neo4j, CLI end to end: `review --store neo4j` before ingest exits 2 with the hint. After `ingest daycare-ma`, `review samples/daycare/missing-exam --llm fake --store neo4j --config grounded` exits 0 with one PROPOSED MISSING DC-02 cited to 606 CMR 7.04(7). The graph holds the packet's 3 documents and 5 SUBJECT_TO edges; the trajectory has GRAPH_LOADED, RETRIEVAL and 12 RULE_RESULT events, and no VERDICT or ACTION.
- Left / known issues: the propose prompt does not yet show passage neighbors (KR-04 is available in the store and the IT).
- Next: M2-4, the seeded test-set generator and 25 labeled daycare packets.

### 2026-12-01 — M2-2 Neo4j knowledge layer and `ingest` (sub-slice 2 of 5)
- Done:
  - Core `knowledge/` (domain-free):
    - `Embedder` + `MiniLmEmbedder` (local all-MiniLM-L6-v2, 384 dims);
    - `Chunker` (KR-01: one chunk per passage; long passages split into overlapping windows with ids `<passageId>~n`);
    - `NamedQuery`: every Cypher statement is a resource under `cypher/` with declared parameters, checked on every call (KR-07); only three read queries are tool-visible (missingDocuments, requirementsFor, citationsFor);
    - `Neo4jGraph`, which runs named queries only; `Neo4jKnowledgeStore` (vector search filtered by plugin, passages for requirements, neighbors, packet load, tool queries); `CorpusIngestor` (idempotent MERGEs, stale chunks removed, NEXT within each source, ordered REQUIRES/CHECKED_BY/CITES); `Neo4jConnection` (env only).
  - `KnowledgeStore` gained `neighbors`, `loadPacket` (KR-06) and `query`. `InMemoryKnowledgeStore` answers the same tool queries, checked row for row against Neo4j in the IT.
  - CLI `enrollcheck ingest <pluginId>`; `docker-compose.yml` (Neo4j 5.26.32 community, password from `.env`).
  - CI: a second job runs `mvn verify -Pintegration` (Testcontainers, no secrets); the Maven cache now restores across POM changes.
- Evidence:
  - `mvn -q test`, exit 0 (counts in the commit message).
  - `env -u ANTHROPIC_API_KEY mvn -q verify -Pintegration`, exit 0:
    - `Neo4jKnowledgeStoreIT` 8/8: KR-01 re-ingest is identical, KR-02 top-k with scores and split passages collapse, KR-03 plugin filter, KR-04 neighbors, KR-05 regulation count unchanged after packet load and reads, KR-06 missingDocuments and in-memory parity, packet reload replaces documents;
    - `DaycareRetrievalIT` 4/4: the real corpus ingests 494 passages; a physical-exam question finds 606 CMR 7.04(7), a religious-exemption question finds 7.04(8), and a library-card query never returns the stub plugin's passages;
    - `AnthropicLlmClientIT` skipped (no key, no spend).
  - `java -jar enrollcheck-app/target/enrollcheck.jar ingest daycare-ma` against a throwaway Neo4j container, twice: "5 document types, 5 requirements, 12 rules, 494 passages in 969 chunks (embeddings: all-minilm-l6-v2)" in about 8 s, with the same counts both times. Each requirement's CITES edges point to its 606 CMR 7.04/7.08 sections.
- Left / known issues:
  - Re-ingest removes stale chunks but not stale requirements or rules; nothing renames them yet.
  - The Retriever and Reviewer don't use the new store methods yet (M2-3).
- Tried but didn't work: Cypher `collect` returned rule ids in a different order from the in-memory store; edges now carry an `order` and queries sort before collecting.
- Next: M2-3, review configs, graph tools and the Reviewer.

### 2026-12-01 — M2-1 corpus, standard checks, daycare-ma plugin (sub-slice 1 of 5)
- Done:
  - Housekeeping: `m1-done` pushed; branch `m2-daycare`; each sub-slice is committed and pushed right away.
  - Corpus: seven EEC regulations as verbatim Markdown in `plugin-daycare-ma/src/main/resources/daycare-ma/corpus/` (494 passages). Tools in `tools/corpus/` (PDFBox extraction, converter, word-level audit, rebuild script). mass.gov blocked automated fetches, so the owner downloaded the PDFs.
  - Core (domain-free):
    - standard checks `signature`, `expiry`, `deadline` (days or business days, after an applicant attribute or a field) and `consistency`, plus `presence: { anyOf: [...] }`;
    - per-kind parameter validation in `RequirementsLoader`, with YAML paths;
    - `RuleOutcome.INDETERMINATE` with notes when a field was not extracted or a date is unreadable (logged in RULE_RESULT);
    - `Evidence.field` for a blank field (report schema now has three evidence forms);
    - `spi/DateValues`; `Corpus.merge`.
  - `plugin-daycare-ma`: DC-01..05 per SPEC section 5 with D11 values from 606 CMR 7.04; rules `DC-01:immunization-content` (dose dates; exemption signer and signature) and `DC-03:contact-count`; reminder template; samples in `samples/daycare/`.
  - `PresenceCheckTest.signatureIsNotImplementedYetAndProducesNoFinding` (M1 placeholder) replaced by `signatureIsIndeterminateWithoutExtraction` and `signatureFailsWithUnsignedWhenBlank`, with the owner's approval.
- Evidence:
  - `mvn -q test`, exit 0: 149 tests (core 110, plugin-stub 5, plugin-daycare-ma 24, app 10), 0 failures.
  - Domain deny-list grep on `enrollcheck-core/src/main`: no matches (also `CoreBoundaryTest`).
  - `tools/corpus/build-daycare.sh ~/Downloads <work>`: every file `added 0`, `unexplained 0`; the rebuilt corpus is byte-identical to the committed one.
  - `java -jar enrollcheck-app/target/enrollcheck.jar review samples/daycare/missing-exam --llm fake --approver auto_reject`, exit 0: one MISSING DC-02 finding cited to "606 CMR 7.04(7) Children's Records"; checks needing fields the offline fake does not extract are INDETERMINATE with notes; the reminder is rejected by policy.
- Left / known issues:
  - Checks find documents by declared type; a type the Reviewer corrects is not used yet.
  - Business days skip weekends only; holidays come with M4 (I-9 corpus).
  - Owner questions: DC-03 address, DC-04 one-year consent validity (DECISIONS D11).
- Tried but didn't work: a first converter pass dropped two lone "9" cells of the 7.10 ratio table as page numbers; numeric lines are now dropped only at page edges.
- Found and fixed: `DC-03:contact-count` reported MISSING when the extraction recorded no contact fields at all (seen with the offline fake). It now reports only on contact fields it can see.
- Next: M2-2, the Neo4j knowledge layer and `ingest`.

### 2026-12-01 — M1 core skeleton (done)
- Done:
  - Maven multi-module build:
    - parent POM, Java `release 21`, Akka 2.6.21 / Scala 2.13;
    - modules `enrollcheck-core`, `plugin-stub`, `enrollcheck-app`;
    - Surefire excludes `@Tag("integration")`; `-Pintegration` runs them with Failsafe.
  - Pinned versions: anthropic-java 3.16.0, PDFBox 3.0.8, Jackson 2.23.0, json-schema-validator 1.5.9, picocli 4.7.7, JUnit 6.1.3, AssertJ 3.27.7, ArchUnit 1.5.1, logback 1.5.38.
    - json-schema-validator stays on 1.5.9 because 3.x is built on Jackson 3.
  - Core pieces:
    - plugin SPI (`EnrollCheckPlugin` as in SPEC section 4) and a ServiceLoader `PluginRegistry` that rejects inconsistent plugins;
    - `ManifestLoader`, which rejects a bad packet before any session or LLM call, with PDF (PDFBox) and TXT/MD extraction (form feed = new page);
    - `RequirementsLoader`, whose errors name the YAML path, and `AppliesWhen`;
    - `RuleEngine` with the `presence` check. The other standard checks parse but report NOT_IMPLEMENTED until M2.
  - Actors, each protocol a sealed interface of records:
    - ReviewSupervisor; SessionActor, with one Behavior per phase;
    - RetrieverActor (in-memory store, blocking dispatcher, pipeToSelf);
    - ReviewerActor: tool loop through `LlmClient`, schema-validated tool input, one corrective retry, per-session caps, restart-with-backoff supervision;
    - stub JudgeActor; ApprovalActor behind an `Approver` interface;
    - TrajectoryLogger: JSONL with strictly increasing seq.
  - `RetryingLlmClient`, 3 attempts with backoff (NFR-04). `AnthropicLlmClient` runs on the async SDK with the SDK's own retries off, model and effort pinned, and no sampling parameters.
  - report.json with a JSON schema, and a Markdown summary.
  - `plugin-stub`: a synthetic `library-card` domain with one presence rule.
  - CLI `enrollcheck review <dir> --llm fake|claude --approver console|auto_reject`, with a console approver.
  - Samples in `samples/stub/`; CI workflow `.github/workflows/ci.yml`.
  - SPEC FR-11 reworded: the session runs the rules in code after extraction, and rules are not Reviewer tools. DECISIONS updated for D3, D8, D9 and FR-11.
- Changes from the plan:
  - The session reports to the supervisor rather than straight to the caller, so a session that dies still gets the caller an answer.
  - Tools are sent without `strict: true`, because strict mode rejects some schema keywords we use (`minItems`, `minLength`); our own schema validation and the corrective retry stand in for it.
  - The server-side refusal `fallbacks` parameter is not used: it is beta-only and the client is on the non-beta Messages API.
  - The sample packets are TXT/MD only; PDF extraction is covered by the unit tests.
- Spec review (spec-reviewer subagent) found 15 issues. Fixed:
  - FR-23: a plugin rule that throws now gives a FAILED report (it used to kill the session).
  - FR-05: the Reviewer sees and may report only applicable requirements.
  - NFR-04: separate `llm.request-timeout` (90s per HTTP call) from `timeouts.reviewer` (now 600s per tool loop). A failed step stops the workers, so late answers can't trigger paid calls.
  - FR-20: retried attempts are logged as LLM_REQUEST.
  - NFR-01: a timed-out approval is cancelled in ApprovalActor; a late decision is logged as ignored, never as APPROVED.
  - SPEC section 4: plugins load requirements via `RequirementSet.fromYaml` (spi); an ArchUnit test limits plugins to `core.spi` + `core.model`.
  - FR-01: an empty document list and document types the plugin doesn't define are rejected before any LLM call.
  - CLI wait covers one approval per action type; message lists copied; effort logged at SESSION_STARTED.
  - New tests for FR-03 (clock independence), FR-08 (RETRIEVAL payload), FR-15 (Judge-rejected findings never reach an action); the IT now also runs a second tool-loop turn.
- Evidence:
  - `mvn -q test`, exit 0, run 3 times in a row: 82 tests (core 67, plugin-stub 5, app 10), 0 failures. (One earlier run failed to compile because a second Maven build ran concurrently; it did not recur.)
  - `env -u ANTHROPIC_API_KEY mvn -q verify -Pintegration`, exit 0: `AnthropicLlmClientIT` ran under Failsafe and was skipped (no key).
  - `mvn -q -DskipTests package` builds `enrollcheck-app/target/enrollcheck.jar`. `echo approve | java -jar enrollcheck-app/target/enrollcheck.jar review samples/stub/missing-address --llm fake --out <tmp>`, exit 0: status COMPLETED, one MISSING LC-01 finding cited to "2 Proof of address", reminder APPROVED, report.json and trajectory written.
  - Domain deny-list grep on `enrollcheck-core/src/main`: no matches (also `CoreBoundaryTest`).
  - Akka 2.6.21 runs on local JDK 24 (target 21). It prints `sun.misc.Unsafe` deprecation warnings only.
  - Real Claude calls (`claude-opus-5-5`):
    - `mvn -q verify -Pintegration` with the key set, exit 0: `AnthropicLlmClientIT` passed, not skipped. Turn 1 used 411 in / 50 out tokens and called the tool. Turn 2 sent the assistant turn back with the tool result and got 487 in / 84 out. About $0.006.
    - `echo approve | java -jar enrollcheck-app/target/enrollcheck.jar review samples/stub/missing-address --llm claude --out <tmp>`, exit 0: COMPLETED. 2 LLM calls, 2 tool steps, 2411 in / 477 out tokens, $0.0192.
      - Claude extracted all four application-form fields with page numbers and submitted no extra findings.
      - The rule reported MISSING LC-01 with its citation, and the reminder was approved at the console.
      - The trajectory has 16 events with strictly increasing seq.
    - Total real spend for M1: about $0.025.
- Left / known issues:
  - CI on branch `m1-core` is green (commit 0d21572): https://github.com/DBAA21/Reins-EnrollCheck/actions/runs/46787163756. `main` gets it once the PR is merged.
- Secrets rule updated: the key is kept in the local, git-ignored `.env`, loaded into the environment, and never committed (CLAUDE.md, WORKFLOW.md).
- Tried but didn't work: json-schema-validator 3.0.9 (Jackson 3).
- Next: real call, push for CI, `/finish-slice M1`, tag `m1-done`; then `/plan-slice M2`.

### 2026-12-01 — Setup: repo and workflow
- Done:
  - The v0.1 requirements became the single docs/SPEC.md. The earlier interview draft was replaced (it was never committed); its deadline, Akka version and cost-cap ideas were carried into docs/DECISIONS.md.
  - SPEC changes:
    - section 10 now names docs/SPEC.md as the spec's location;
    - NFR-07 now reads "pinned model ID and effort level" instead of "Temperature 0", because `claude-opus-5-5` rejects sampling parameters.
  - Created docs/DECISIONS.md: D1–D12, build settings (Java 21, Akka 2.6.21 from Maven Central, `claude-opus-5-5`, per-session caps 20 LLM calls / 40 tool steps / $1), and the DESIGN.md ↔ SPEC enum mapping. The mapping was also added to DESIGN.md as pattern i.
  - Merged the workflow files:
    - CLAUDE.md;
    - .claude/settings.json and the Stop hook script .claude/hooks/run-tests.sh;
    - the spec-reviewer agent;
    - the plan-slice and finish-slice skills.
    - docs/WORKFLOW.md now lists M1–M4 instead of M1–M6.
  - Extended .gitignore.
- Evidence:
  - Stop hook exit codes, tested by hand: stop_hook_active true → 0; no pom.xml → 0; only docs/*.md changes → 0; code change with a broken pom → 2, with the mvn output on stderr.
  - `.claude/settings.json` parses as JSON.
- Left / known issues:
  - Open decisions: D1, D2, D5, D10, D11, D12.
  - Verify Akka 2.6.21 on Java 21 in M1.
- Tried but didn't work: —
- Next: new session, plan mode, `/plan-slice M1`.

# Core changes for onboarding-ma (M4 portability log)

SPEC section 13, M4: `git diff --stat m4-baseline..HEAD -- enrollcheck-core enrollcheck-web frontend` is empty, or
every change is listed here with its reason. A core change is a finding about the abstraction, not something to
hide.

Baseline: tag `m4-baseline` (commit d8f5f7b, the end of the reopened M3).

| Path | Change | Reason | Abstraction finding |
|---|---|---|---|
| `enrollcheck-web/pom.xml` | `plugin-onboarding-ma` added as a runtime dependency | The web app finds plugins with ServiceLoader on its classpath; a new plugin JAR must be on it. No code depends on the plugin (runtime scope; `WebBoundaryTest` forbids plugin imports) | Adding a domain still means editing a pom, not code. PX-05 (a `plugins/` folder the app scans) would remove this step; it is a Could and not built |
| `enrollcheck-web/src/test/java/.../SecondPluginTest.java` | New test | Evidence for M4's criterion that the second domain's form and findings come through the unchanged API. It reads every domain word from the API and names only the plugin id | None: a test, no production change |

`enrollcheck-core`: no change. `frontend`: not in this repository's history yet (owned by another session).

Changes outside the measured paths, for the record:
- `enrollcheck-plugin-testkit`: `FoundIssue` gained `summary` (FR-10's finding summary, missing from the testkit's view).
- `enrollcheck-cli`: the test-set generator renders `{{value}}` templates in applicant attributes (onboarding's deadlines count from the applicant's start date). Daycare's committed packets are byte-identical (`GeneratorDeterminismTest`).
- `enrollcheck-cli` and `enrollcheck-bom` poms: the new plugin as a runtime dependency / managed version.

After M4 (M5, not part of the M4 check, which is measured at the M4 commit): enrollcheck-web gained the document
viewer and citation passage endpoints, the frontend routes and the Maven frontend build, and shows the plugin API
1.4.0 fields (DECISIONS "Document viewer API", "Citation passages API", "Serving the frontend", "Plugin API 1.4.0").
`enrollcheck-core` production code: still no change.

## Line B: organization knowledge (M4, 2026-12-06)

Organization knowledge is a platform feature, not a domain change, so it does change `enrollcheck-core` and
`enrollcheck-web`. None of it names a domain (CoreBoundaryTest and WebBoundaryTest deny-lists pass), and
enrollcheck-plugin-api is unchanged (1.4.0). Both plugins use it the same way.

| Path | Change | Reason | Abstraction finding |
|---|---|---|---|
| `core/knowledge`: `OrgKnowledge`, `KnowledgeScope`, `PassageScope`, `PolicyChunker`, `PolicyIndex`, `Neo4jPolicyIndex`, `InMemoryPolicyIndex`, `IngestStatus`; `KnowledgeStore` (shared + own and own-only search), both stores; `NamedQuery` Kind.POLICY and six cypher files; `Neo4jGraph.write` accepts POLICY; `CorpusIngestor` refuses `policy:` ids and scoped plugins | New | KL-01..KL-03, KL-06 | The knowledge layer had one scope (a plugin); it now has two (shared, organization), told apart by the chunkId |
| `core/plugin`: `ScopedPlugin`; `PluginRegistry` refuses the reserved prefix | New | A session's view of its plugin plus its organization's snapshot, without a plugin-api change | `plugin.corpus()` is read in many places; a decorator was enough to scope all of them |
| `core/actors`: `RetrieverActor` (scope, policy top-k), `ReviewSupervisor.SubmitPacket` (an `OrgKnowledge` component; old constructors kept), `SessionActor` (one statement: the retriever's scope), `ReviewerPrompts`, `ReviewerTools`, `ReviewerActor`, `JudgePrompts`, `JudgeActor` (policy section and note only when there are policies), `PolicyIndexer` (new) | Changed / new | KL-03, DR-12 | Prompts without policies are byte-identical (`PromptByteIdentityTest`) |
| `core/store`: `PolicyDocument`, `PolicyPassage`, `PolicyStore`, `PolicyJobs`, `InMemoryPolicyData`; `core/config/KnowledgeSettings`; `reference.conf` (`enrollcheck.knowledge`, the indexing dispatcher) | New | DR-12 | — |
| `enrollcheck-store`: `V7__policy_documents.sql`, `PgPolicyStore`, `PgPolicyJobs` | New | DR-12, KL-02 | — |
| `enrollcheck-web`: knowledge API, repository, service, backend config, platform plugins API, citation resolver in the views, organization-scoped passages, the snapshot in `ReviewService`, seeding a list of organizations with sample policies (local) | New / changed | KL-01..KL-03, KL-06, UI-14, DR-12, DR-18 | — |
| `enrollcheck-cli`: `KnowledgeStores` reads `IngestStatus` | Changed | Shared with the web's ingest status | — |

`frontend`: no change (`git diff --stat origin/main -- frontend` is empty on the line B branch).

## M3 line A: approvals and accounts (2026-12-05/06, branch `m3-approvals`)

Core changes after M4, made for requirements v0.3 (none for a domain; the deny-list check passes). Not part of the M4
portability measurement.

| Path | Change | Reason |
|---|---|---|
| `core.approval`: `ApprovalMode`, `PendingApproval`, `ApprovalStore` (+ `InMemoryApprovalStore`), `ApprovalListener` | New | DR-11: approval requests are stored rows; each row change is one atomic transition with its audit event |
| `core.actors.ApprovalActor` | New durable path (`durable`, `supervisedDurable`, `Open`, `Decide`, replies `Accepted` / `Refused`); attached (wait) path unchanged | Hand-off mode: the actor reloads, re-arms timers from stored due times, records decisions and runs approved actions |
| `core.actors.ApprovalDeps` | New | Hand-off wiring kept apart from `SessionDeps` (line B also edits `SessionDeps`) |
| `core.actors.SessionActor` | `handingOff` phase and a `create` overload with `ApprovalDeps`; execution goes through `ExecutionGate` | The session stores its requests before SESSION_COMPLETED |
| `core.actors.ReviewSupervisor`, `ReviewSystem` | Overloads with `ApprovalDeps`; the `approvals` cluster singleton (restart with backoff); `Open` after a hand-off | |
| `core.action.ExecutionGate`; `ActionExecutor.existing` (default empty) | New | One call site of `execute` (ArchUnit), idempotent re-runs |
| `core.store.OutboxStore.find`, `OutboxStoreExecutor.existing` | New method | Review finding 3 |
| `core.report.ApprovalAudit` | One APPROVAL_DECIDED per action; `unnamedDecisions` | M3 "every approval names its user" |
| `core.config.EnrollCheckSettings`, `reference.conf` | `approval.retry-delay`, `approval.executor-max-attempts`, `timeouts.decision` | |
| `core.secrets.Pseudonymizer` | New (HMAC-SHA256) | DR-14 stores emails and addresses only as keyed pseudonyms; crypto stays in `core.secrets` |
| `core.store.SignInAttemptStore` (+ in-memory) | New | DR-14 |
| `core.store.UsageStore`; `InMemoryPacketData` implements it | New | DR-15 |

## Line S: organization settings and time zones (2026-12-07, branch `m5-org-settings`)

Platform features (the Settings screen, DR-17), not domain changes; no domain words (the deny-list checks pass).
enrollcheck-plugin-api is unchanged (1.4.0); the rule engine and `core.requirements` are unchanged (they judge against
the packet's as-of date, which the web tier now makes in the organization's zone).

| Path | Change | Reason |
|---|---|---|
| `core.store.OrganizationSettings` | New record | An organization's sender name, escalation contact, time zone and last save |
| `core.store.OrganizationStore` | `create(name, timeZone)`, `createWithFirstAdmin(..., timeZone, ...)` (the old signatures are default methods), `settings`, `saveSettings` | Settings saved with the name in one step; the default zone written at creation |
| `core.store.InMemoryOrganizationStore` | Implements the above; the duplicate check excludes the organization's own row | Tests and the CLI |
| `core.store.UsageStore` | `monthly(orgId, from, to, zone)`; the old three-argument method is a default (UTC) | An Org admin's months in the organization's zone |
| `core.store.InMemoryPacketData` | Months bucketed in the given zone | Same |
| `enrollcheck-store`: `V10__organization_settings.sql`, `PgOrganizationStore`, `PgUsageStore` | New migration and methods | Same, on PostgreSQL |
| `enrollcheck-web`: `SettingsController`, `OrgTime`, `TimeSettings`, `TimeZones` (new); `AuthController`, `PlatformController`, `SeedData`, `PacketService` (as-of line), `EscalationNotices`, `WebApprover` (a default listener method with the escalation time), `UsageController`; `application.yml`, `application-local.yml` | New / changed | The Settings API and DR-17 |
| `frontend`: `types.ts`, `format.ts`, `Auth.tsx`, `SettingsPage.tsx`, mock fixture, `format.test.ts`; vitest in `package.json` and CI | Changed (add-only) | Times in the organization's zone |

## Line R: organization requirements (2026-12-07, branch `m5-org-requirements`)

Core changes for KL-04 and KL-05 (none for a domain; the deny-list check passes). plugin-api unchanged (1.4.0).

| Path | Change | Reason |
|---|---|---|
| `core.requirements`: `OrgRequirement` (Added, Tightened), `OrgRequirements`, `Tightening`, `RequirementMerge` | New | The per-review snapshot, the KL-05 limits and the merge |
| `core.requirements.RuleEngine` | A tightened check's findings also cite its policy passage | Owner 15 |
| `core.plugin.ScopedPlugin` | Carries `OrgRequirements` and the merged set; `of(…, requirements)`, `forView`, `requirementsOf`, `mergedOf`, `bare` | Everything reading `plugin.requirements()` sees the changes without an API change |
| `core.plugin.PluginRegistry` | Refuses requirement ids starting `ORG-` | Reserved for organizations |
| `core.actors.OrgRequirementKnowledge` | New decorator of the session's KnowledgeStore | Graph tools and retrieval, same for both backends (owner 10) |
| `core.actors.ReviewSupervisor.SubmitPacket` | `requirements` component, `of(...)` + `with...` factories; two new rejections | |
| `core.actors.SessionActor`, `ReviewerPrompts`, `JudgePrompts` | Wraps the store; SESSION_STARTED `orgRequirements`; ORG lines escaped and marked | Byte-identical without changes (`PromptByteIdentityTest`, incl. the pinned WITH_POLICIES hash) |
| `core.knowledge.InMemoryKnowledgeStore` | Reads the bare plugin's requirements | Like the graph |
| `core.store`: `RequirementOverride`, `RequirementStore`, `ReviewSnapshot`, `InMemoryRequirementData`; `PolicyStore.Removal` + `requestRemoval(org, doc, superseded)`; `InMemoryPolicyData` (shared monitor) | New / changed | Storage, snapshot, cited-policy guard |
| `enrollcheck-store`: `V11__requirement_overrides.sql`, `PgRequirementStore`, `Pg` (transaction helper), `PgPolicyStore` (removal transaction) | New / changed | |

`frontend`: no change (`git diff --stat origin/main -- frontend` is empty).

## Line O: organization offboarding (2026-12-07, branch `m5-offboarding`)

DR-16, minimal (delete only). No domain words (CoreBoundaryTest passes); plugin-api unchanged (1.4.0).

| Path | Change | Reason |
|---|---|---|
| `core.offboarding`: `OffboardingJob`, `OffboardingStore`, `InMemoryOffboardingStore`, `OrgGraph`, `OffboardingHooks`, `OffboardingSettings` | New | The job, its fenced queue, and what the host app does |
| `core.actors.OffboardingActor` | New | DRAIN → GRAPH → FILES → DATABASE → VERIFY → DONE |
| `core.actors.ReviewSupervisor` | `StopOrganization`, `ORGANIZATION_DELETED` | Stop and refuse an organization's reviews |
| `core.actors.ApprovalActor` | `ForgetOrganization` (durable; attached mode answers at once) | Drop its requests and timers |
| `core.llm.ModelResolver` | `evict`, `cached` | Drop clients holding decrypted keys |
| `core.knowledge`: `NamedQuery` Kind.OFFBOARD + `COUNT_ORG_NODES` and four cypher files; `Neo4jGraph.deleteBatch`; `Neo4jOrgGraph`; `InMemoryPolicyIndex` is an `OrgGraph` | New / changed | Graph deletion through named queries only |
| `core.files`: `FileStore.list/deleteAll`, `LocalFileStore` | New methods | The organization's folder with temporary files |
| `core.store`: `OrganizationStore.active` (default); `InMemoryOrganizationStore` lifecycle; `removeOrganization`/`rowsOf` on the in-memory stores; `PacketStore`, `ApprovalStore` docs | Changed | In-memory parity |
| `enrollcheck-store`: `V12__organization_offboarding.sql`, `PgOffboardingStore`; lifecycle filters in `PgPolicyJobs`, `PgApprovalStore`, `PgPacketData`; `PgOrganizationStore.active` | New / changed | |
| `enrollcheck-web`: `OffboardingController`, `OffboardingService` (new); `SecurityConfig`, `CurrentAccountFilter`, `SignInLimiter.accountKey`, `PacketService`, `PacketRepository.evict`, `PacketProgress.forget`, `ReviewService.stopOrganization`, `KnowledgeBackend.graph`, `KnowledgeConfig`, `StoreConfig`; `pom.xml` testcontainers-neo4j (test) | New / changed | |

`frontend`: no change.

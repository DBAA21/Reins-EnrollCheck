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

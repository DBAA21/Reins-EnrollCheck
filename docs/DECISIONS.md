# EnrollCheck — Decisions

This file records the choices behind docs/SPEC.md (v0.2 since 2026-12-02). It tracks the decisions D1–D15 from SPEC section 15, plus the build settings fixed during setup. Section numbers in rows written before 2026-12-02 refer to SPEC v0.1 (v0.1 → v0.2: 4 → 5, 7 → 8, 10 → 11, 11 → 13, 13 → 15). When a decision is settled, it is folded into the relevant SPEC section and marked settled here.

Status values:
- **settled**: decided; build on it.
- **default for now**: the working choice; it can still change, and a change is logged in docs/PROGRESS.md.
- **open**: not decided. The recommended default from the spec is shown, and the build may use it until the decision is made.

## D1–D15 (SPEC section 15)

| # | Decision | Status | Choice | Reason |
|---|---|---|---|---|
| D1 | Final deadline and milestone dates | settled (not yet folded into SPEC) | Deadline 2026-12-15, confirmed by the owner in the setup interview on 2026-12-01. Milestone dates in SPEC section 13 still need to be filled in | About two weeks; scope is sized to it |
| D2 | Evaluation format and test-set size | settled (not yet folded into SPEC) | The course sets no extra requirements. 25 packets per plugin: 20 from the seeded generator and 5 hand-written hard cases (inconsistent date formats, nickname vs legal name, declared type ≠ real type, a semantic inconsistency only an LLM can catch, a near-deadline edge case). Each plugin's set is split 5 dev / 20 test, and only test-set numbers are headline results. At least 20% of packets are clean. Each configuration also gets a hand-check of 30 findings | Confirmed in the setup interview. The dev/test split keeps prompt iteration off the reported numbers |
| D3 | Packet input format | default for now | (a) manifest + text-based PDF/TXT/MD, local extraction with Apache PDFBox | Quotes can be checked in code (FR-12, NFR-02) |
| D4 | LLM client library | settled | (a) Anthropic Java SDK (`com.anthropic:anthropic-java`); exact version pinned in the milestone that adds it | There is no midterm repo using Spring AI; the SDK's async client returns CompletableFuture for pipeToSelf |
| D5 | Embedding model | settled (not yet folded into SPEC) | (a) local in-process all-MiniLM-L6-v2 (langchain4j, as in HW3), stored in the Neo4j vector index. Qdrant is not used | Chosen in the setup interview: free, offline, and works in CI (NFR-09) |
| D6 | Human interface | settled (SPEC v0.2, 2026-12-02) | Staff work only in the web app (SPEC section 4); the CLI is for developers (ingest, scripted review, eval). The static report.html from the slice after v0.1's M3 stays as a developer/CLI artifact; its `AuditRows` and `StatusMapping` are reused for the web audit log and status labels. Earlier choice (superseded): CLI approvals, browser app as a stretch | v0.2 makes the web app the staff interface |
| D7 | Repository and starting point | settled (SPEC v0.2, 2026-12-02) | One public repo, Reins-EnrollCheck, written from scratch, with the v0.2 module table (SPEC section 11): bom, plugin-api, plugin-testkit, core, web, frontend, cli, plugin-stub and the two plugins. Plugins move to their own repos after submission (SPEC section 12). HW3 and HW4 are references only | Clean module graph for the core/plugin boundary, and plugins that can be extracted mechanically |
| D8 | Cluster setup | settled (M3-6) | (b) single node, Supervisor as cluster singleton, no sharding. `core.actors.ReviewSystem` starts the node with `enrollcheck-cluster.conf` (provider cluster, artery on 127.0.0.1 port 0, self-join) and `ClusterSingleton.init` for the Supervisor; the CLI and eval ask its proxy. Unit tests still spawn the Supervisor directly | Shows the cluster concept (SPEC section 7) without multi-node work |
| D9 | Finding type for missed deadlines | default for now | Add LATE | A late record and an expired one need different fixes, and the I-9 and PFML rules are deadline rules |
| D10 | What config 1 includes | settled (not yet folded into SPEC) | Pure LLM baseline: no tools and no rules. All three configs (LLM only; LLM + RAG + graph; full system) run on both plugins | Confirmed in the setup interview; this gives the clearest measure of what grounding adds |
| D11 | daycare-ma values | settled (owner confirmed values and the DC-04 mapping, 2026-12-02) | Taken from 606 CMR 7.00 (Mass. Register #1459, 12/24/21), corpus file `eec-606-cmr-7.md`. **Exam validity: 12 months** (7.04(7)(a)13.b "a complete physical examination within one year prior to admission"; 7.04(7)(b)1 "annual physical examinations"). **Emergency contacts: at least 1**, with name and telephone (7.04(7)(a)1.d names "the person to contact in case of emergency", one person, no larger count; it also asks for an address, which SPEC DC-03 leaves out: owner question). **Immunization depth: presence + provider signature + dates** (7.04(7)(a)13.a certification by a physician, nurse practitioner or physician assistant), plus a 12-month expiry on the certification date because updated immunizations are part of the annual record (7.04(7)(b)1). **Exemptions** (7.04(8)(a)): a parent's written religious objection, or documentation from a physician, nurse educator or physician assistant; an exemption satisfies DC-01 presence. **DC-04**: 606 CMR 7.00 has no "enrollment agreement" provision; DC-04 maps to the signed parental consents and acknowledgments in 7.04(7)(a)3–12 and 15 (cites 7.04(7) and 7.08(6)). 7.04(9) makes consents valid for one year; DC-04 keeps SPEC's MISSING/UNSIGNED and adds no expiry (owner question) | Values come from the regulation text, not memory. Confirmed by reading the PDF the owner downloaded on 2026-12-01 |
| D11a | DC-01 12-month immunization expiry | open (owner, 2026-12-03: decide later) | The rule and labels still apply D11's 12-month expiry on the immunization certification date. In the real config 3 eval the Judge rejected both such EXPIRED findings (dc-g03, dc-g20): 606 CMR 7.04(7)(a)13.a and (b)1 set no expiry for an immunization certificate, only for the physical exam. Options: keep it and cite the annual-update basis more explicitly, or drop it and relabel DC-01 EXPIRED in the generator and test set (then re-run the configs) | Found by the Judge on 2026-12-03 (`eval/results/daycare-ma-claude-20261203-004200/`) |
| D12 | Nonresident-alien withholding form | settled (owner, 2026-12-03; folded into SPEC OB-04) | (a) No variant: OB-04 is "Form M-4 on file and signed" for every employee (presence, signature; no appliesWhen). DOR lists no Form M-4A. Its employee withholding forms are Form M-4 (every employee; without one, withholding is at the single rate with no exemptions), M-4-MS (nonresident military spouse, renewed yearly) and M-4P (pensions and annuities, not onboarding). A Comptroller policy (about 2006) says nonresident aliens use the regular M-4 and file a new one each year if they claim exemption; treaty claims use federal forms (W-8BEN, 8233), outside DOR. Rejected: (b) an M-4-MS variant, (c) a yearly re-filing rule from the old Comptroller policy alone. The applicant form's tax-residency field is no longer used by any requirement (owner question). Sources: mass.gov Form M-4 (PDF updated 2026-02-19), Withholding Tax Guide, DOR withholding tax forms list. mass.gov refuses automated downloads, so the M-4 PDF and the guide are still to be downloaded by the owner before they go into the onboarding corpus | Checked by web search on 2026-12-03, as D12 asked, before OB-04 is written |
| D13 | Web stack | settled (owner, 2026-12-02) | (a) Spring Boot web layer (REST, uploads, server-sent events) hosting the ActorSystem and the Supervisor singleton (D8), with React, TypeScript, Vite and Tailwind in `frontend/`, built by Maven into enrollcheck-web. Versions pinned in the slice that adds them | Uploads and live updates built in; keeps Spring AI open (D4) |
| D14 | Design guidance | settled | The IBM file from awesome-design-md, adapted as DESIGN.md (provenance in its header, commit fcc7028). Already in use since setup; its tokens go into the Tailwind theme in M1 | Light, dense, reading-friendly; already adopted |
| D15 | Sign-in | settled (owner, 2026-12-02) | (b) simple local accounts with Staff and Admin roles (UI-13), in the reopened M3. Every ApprovalDecision records the signed-in user (FR-16, UI-08) | The owner chose accounts over typed names |

## Build settings fixed at setup (2026-12-01)

| Topic | Status | Choice | Reason |
|---|---|---|---|
| Java version | settled | Java 21 (records, sealed interfaces). If Akka 2.6.21 misbehaves on 21, compile with `--release 17` and log it | SPEC section 10; no midterm constraint |
| Akka version | settled | Akka 2.6.21 (`akka-actor-typed_2.13`, `akka-cluster-typed_2.13` for D8, `akka-actor-testkit-typed_2.13`), from Maven Central | Last Apache-2.0 Akka line; later versions are BSL and need a token from Akka's own repository |
| Akka in CI (NFR-09) | settled | No repository token or secret needed: every dependency resolves from Maven Central | NFR-09 requires CI to pass with no secrets set |
| Claude model | settled | `claude-opus-5-5` for Reviewer and Judge (and config 1), set in application.conf, effort fixed at `medium` | Current default model; one model and one effort keep the three configs comparable |
| Model pricing (for the cost cap) | settled | $4 per 1M input tokens, $20 per 1M output tokens, $0.20 per 1M cache-read tokens; kept in config next to the model ID | Needed to turn logged tokens into a dollar cap |
| Per-session caps (NFR-06) | settled | 20 LLM calls, 40 tool steps, $1.00 per session, all configurable. Hitting any cap ends the session with BUDGET_EXCEEDED | Enough for a Reviewer tool loop, 2 revise rounds and the Judge; $1 bounds a runaway session |
| Reproducibility (NFR-07) | settled | Pinned model ID and fixed effort instead of temperature 0; SPEC NFR-07 updated on 2026-12-01 | `claude-opus-5-5` rejects `temperature`/`top_p`/`top_k` with a 400 error, so "Temperature 0" could not be met |
| Plugin API surface (SPEC v0.1 section 4) | superseded (SPEC v0.2 PX-01, 2026-12-02): `core.spi` and the model types its signatures use move into the enrollcheck-plugin-api module in the reopened M1; plugins depend only on it (plus testkit in test scope) | Earlier status: default for now (owner to confirm) | Plugins may use `org.enrollcheck.core.spi` and the immutable value types in `org.enrollcheck.core.model` that spi signatures use (Evidence, FindingType, ...). Enforced by `PluginBoundaryTest` (ArchUnit) | SPEC says "only the spi package", but `ReviewRule` must return model types; the alternative is moving those types into spi |
| Knowledge layer versions | settled (M2-2) | Neo4j image `neo4j:5.26.32-community` (5 LTS line, released 2026-11-05) for docker-compose and Testcontainers; `org.neo4j.driver:neo4j-java-driver` 6.3.0; `dev.langchain4j:langchain4j-embeddings-all-minilm-l6-v2` 1.22.0-beta32 (the HW3 version; the ONNX model is bundled, about 90 MB); Testcontainers 2.0.5. Chunks: one per passage, falling back to 180-word windows with 30-word overlap (MiniLM reads at most 256 word pieces) | Versions at least two weeks old; the model runs offline in CI (D5, NFR-09) |
| CI dependency cache | settled (M2-2) | `actions/cache` on `~/.m2/repository` with `restore-keys: m2-` instead of setup-java's exact-key cache | The first M2-1 run failed with 429 Too Many Requests from Maven Central after a POM change emptied the cache; a rerun passed |
| daycare-ma corpus | settled (owner, 2026-12-01) | The full verbatim text of seven EEC regulations, one Markdown file each, one passage per section intro and numbered subsection (494 passages): 606 CMR 7.00 (cited by DC-01..05), and 3.00, 5.00, 10.00, 14.00, 15.00 and 102 CMR 1.00 as retrieval neighbors. Built from the owner-downloaded PDFs by `tools/corpus/build-daycare.sh` with a word-level audit (no word added). The residential amendment .docx is left out: it is an older version of 606 CMR 3.00 | mass.gov refuses automated downloads. The owner asked for every usable file in the RAG store |
| Eval spending in M2 | settled (owner, 2026-12-01) | No real Claude call in M2 until the owner approves a budget: no smoke run and no real eval. Configs 1 and 2 are run with the offline `fake` and `truth` clients. The $15 per run / $60 total caps from the interview stay unconfirmed. They are implemented as `enrollcheck.eval.max-run-cost-usd` / `max-total-cost-usd`: `eval --llm claude` needs `--allow-spend`, refuses to start at the total cap (git-ignored `eval/spend.json`), and stops submitting packets before the run could pass its cap, counting each session in flight at its $1 per-session cap | The owner said "don't spend money yet" |
| Real Claude call in M1 | settled | The one real call in M1's done-criterion is a manual smoke run plus a `@Tag("integration")` test, recorded in PROGRESS.md; CI runs only the fake | M1 asks for one real call and a green CI, and NFR-09 forbids secrets in CI |

## M3 choices (owner, 2026-12-02)

| Topic | Status | Choice | Reason |
|---|---|---|---|
| Judge call granularity (FR-13) | settled | One Claude call per round covers every finding that passed the code pre-check; "separate" means separate from the Reviewer. The tool submit_verdicts must give exactly one verdict per finding id; invalid output gets one corrective retry | Fits the 20-call and $1 session caps; per-finding calls would use 15 calls for 5 findings over 3 rounds |
| Rule-origin findings in the Judge | settled | Rule findings get the pre-check and the Claude Judge like LLM findings. A rejected rule finding becomes UNVERIFIED at once (to the human), with no revision round | Catches extraction errors behind a rule finding; the Reviewer can't revise a code result |
| Withdrawal in a revision round (FR-14) | settled | The Reviewer may withdraw a rejected LLM finding. It ends REJECTED with a final VERDICT event, stays in report.json and the trajectory, and is not counted. Only findings still rejected after the last round become UNVERIFIED | A finding the Reviewer agrees was wrong is not a question for the human; it is still never dropped silently |
| Judge model and timeout | default for now | `enrollcheck.judge.model` (defaults to `llm.model`; the app builds a second client when they differ), `judge.max-revise-rounds = 2`, `timeouts.judge` raised from 120s to 600s | One Judge round is up to 2 calls x 3 attempts x 90s, the same reasoning as `timeouts.reviewer` |
| Pre-check and the eval metric | settled | The code pre-check is `core.verify.CitationCheck`; the eval's `SupportChecker` delegates to it | Config 3's pre-check and the "supported" metric are the same rule by construction |
| Approval timing (FR-17) | default for now | `approval.remind-every = 5m`, `approval.max-reminders = 2`, `approval.escalate-after = 5m` (escalation at 15m). ApprovalActor owns the reminder (fixed delay) and escalation (single timer) timers; the session's `timeouts.approval` (30m) stays as a backstop for an ApprovalActor that never answers (then PENDING_APPROVAL plus ERROR, as in M1). Approvers get non-blocking `remind` and `escalated` notices | Reminders give a human time to answer in an interactive review; escalation always comes before the backstop |
| Action execution (FR-18) | default for now | `ActionExecutor` (core) with `OutboxExecutor`: `<output-dir>/outbox/<sessionId>-<actionId>.txt`, never overwritten, never sent. The session calls it in its `executing` phase, only from an APPROVED decision for that action of a listed type, on the blocking dispatcher. An executor error leaves the action APPROVED with an ERROR event, and the session still completes. `report.ApprovalAudit` checks every trajectory: each ACTION_EXECUTED needs an earlier APPROVED decision for that action, once | The session owns the action state and the sessionId; one call site keeps the gate easy to audit, and ApprovalActor's replies stay as they were |
| D8 in M3 | settled | The cluster-singleton wrap is the last sub-slice of M3, before `m3-done` | Keeps the core change before M4's portability baseline |

## SPEC v0.2 adoption (owner, 2026-12-02)

| Topic | Status | Choice | Reason |
|---|---|---|---|
| FR-11 rule execution | settled | Follow v0.2: standard checks and plugin rules are Reviewer tools. This reverses the 2026-12-01 interview choice (session runs every rule, rules are not tools; row below). Impact: core and Reviewer prompt change in the reopened M2, and the real daycare configs 1–3 are re-run (needs a budget approval) | Owner answer when adopting v0.2 |
| Milestones | settled | Five milestones M1–M5 as in SPEC section 13. M1–M3 are reopened under the v0.2 definitions; their backend parts were done under v0.1 (tags `m1-done`, `m2-done`, `m3-done` stay as history) | Owner answer when adopting v0.2 |
| Module restructure timing | settled | The v0.2 module layout (bom, plugin-api, testkit, web, cli) is built in the reopened M1, before M4 | Plugins move once, and M4 measures portability against the final layout |
| Portability baseline | settled | New tag `m4-baseline` at the end of the reopened M3 replaces `m3-done`. M4 check: `git diff --stat m4-baseline..HEAD -- enrollcheck-core enrollcheck-web frontend` is empty, or each change is in docs/core-changes.md | The web layer and restructure change the core after `m3-done` |
| NFR-07 wording | settled | Keep "pinned model ID and effort level" instead of v0.2's "Temperature 0" | `claude-opus-5-5` rejects sampling parameters (see Reproducibility above) |
| Spec location | settled | The spec stays at docs/SPEC.md (v0.2 says docs/requirements.md) | Existing links, skills and the spec-reviewer point there |

## Interview choices that differ from the current spec (owner to confirm)

Resolved on 2026-12-01: D3 keeps the SPEC (PDFBox text PDFs in M1, plus TXT/MD with form-feed pages); D9 keeps SPEC's five types with LATE; FR-11 follows the interview (SPEC FR-11 updated), and in M1 the Reviewer reports only INCONSISTENT. The other rows are still open.

The setup interview on 2026-12-01 produced these choices. They conflict with the current SPEC or with the defaults above, and nothing has been changed for them yet. Each one needs the owner's confirmation before it is folded into SPEC, or before it is dropped.

| Topic | Interview choice | Current SPEC / default | Impact if adopted |
|---|---|---|---|
| D3 input format (resolved: SPEC kept) | TXT/MD only. Pages are split on form feed (`\f`), so evidence still carries page numbers. A `DocumentTextExtractor` interface keeps PDFBox text PDFs as a stretch goal | Text PDFs via PDFBox (default for now) | The generator does not need to produce PDFs; saves about 0.5–1 day |
| D9 finding types (resolved: SPEC kept) | Six types: MISSING, EXPIRED, UNSIGNED, INCOMPLETE (a blank required field, or too few list items), INCONSISTENT, OVERDUE. OVERDUE replaces LATE and also covers "missing after the deadline" | LATE added to v0.1's four types | DESIGN.md enum mapping (pattern i) needs labels for INCOMPLETE and OVERDUE |
| FR-11 rule execution (resolved: adopted; superseded by SPEC v0.2 on 2026-12-02, see above) | The SessionActor always runs every applicable rule after extraction and gives the results to the Reviewer. The Reviewer keeps regulation search and named graph queries as tools, but rules are not tools | Rules are Reviewer tools | Coverage is deterministic: recall no longer depends on whether the LLM calls the rule runner |
| LLM findings | The Reviewer reports only what rules cannot express (INCONSISTENT, INCOMPLETE). Rules decide the other types from the extracted fields | Not specified | Clear division of labor in the report |
| Eval spend caps | $15 per eval run (`--max-cost` overrides) and $60 project total, tracked in `eval/spend.json`. A run refuses to start once the total is reached. Run eval once per plugin to stay under the per-run cap | Only the per-session caps above | About one full eval per plugin plus dev iterations; little room for re-runs |
| Cut order if late | FR-19 draft editing → `--repeat` runs → KR-04 sentence window → shrink the Neo4j graph to static + packet nodes (no Finding nodes, no cross-packet queries) → D11 depth. Checkpoint for the Neo4j decision: end of the daycare milestone | SPEC v0.1 section 11 cut order (no Neo4j step; v0.2 section 13 has its own) | One more fallback step before scope is lost |
| Milestones (resolved: SPEC v0.2's five, M1–M5) | Six milestones, M1–M6 (core, real API, daycare, eval, onboarding, ship) | Five milestones, M1–M5 (v0.2) | WORKFLOW, skills and PROGRESS use M1–M5 |

## DESIGN.md ↔ SPEC alignment

The DESIGN.md status vocabulary was written before the v0.1 enums. Mismatches:

1. SPEC has finding type **LATE**, and DESIGN.md has no label for it.
2. DESIGN.md has approval state **"Timed out"**, but SPEC has no TIMED_OUT. A pending approval sends reminders and then ESCALATES (FR-17), and a timeout never approves.
3. SPEC has **EXECUTED**, and DESIGN.md has no separate state for it. DESIGN.md's "Approved and sent" also says "sent", but v1 only writes the email to a local outbox (FR-18).
4. SPEC finding status PROPOSED → VERIFIED / REJECTED / UNVERIFIED maps onto DESIGN.md's "second check" line, and that mapping is not written down.
5. SPEC action states PROPOSED and APPROVED are short-lived internal states with no DESIGN.md label.

The mapping below uses only existing DESIGN.md tokens and Lucide icons. **Status: settled (confirmed 2026-12-01).** It was copied into DESIGN.md as "EnrollCheck patterns → i. SPEC enum mapping". DESIGN.md tokens were not changed.

### Finding type → status tag

| SPEC enum | Label | Color pair | Icon (Lucide) |
|---|---|---|---|
| MISSING | Missing | `danger-fg` / `danger-bg` | `file-x` |
| EXPIRED | Expired | `caution-fg` / `caution-bg` | `calendar-x` |
| LATE | Late | `caution-fg` / `caution-bg` | `calendar-clock` |
| UNSIGNED | Needs signature | `warning-fg` / `warning-bg` | `pen-line` |
| INCONSISTENT | Doesn't match | `attention-fg` / `attention-bg` | `equal-not` |

LATE shares the caution pair with EXPIRED: both are date problems. The icon and label tell them apart. Overall packet order becomes: Missing > Expired > Late > Needs signature > Doesn't match > Needs review > Complete.

### Finding status → second-check line / tag

| SPEC enum | Shown as |
|---|---|
| PROPOSED | Second-check line "Not double-checked yet" (`shield`, `neutral-fg`) |
| VERIFIED | Second-check line "Double-checked" (`shield-check`, `success-fg`) |
| REJECTED (during revise rounds) | Not shown to staff; only in the audit trail |
| UNVERIFIED (still rejected after the cap) | Status tag "Needs review" (`info-fg` / `info-bg`, `eye`) plus second-check line "Second check disagreed" (`shield-alert`, `warning-fg`) |

### Action status → approval state

| SPEC enum | Label | Color pair | Icon (Lucide) |
|---|---|---|---|
| PROPOSED, PENDING_APPROVAL | Waiting for approval | `info-fg` / `info-bg` | `clock` |
| APPROVED (before the executor finishes) | Approved | `success-fg` / `success-bg` | `circle-check` |
| EXECUTED | Approved, saved to outbox | `success-fg` / `success-bg` | `circle-check` |
| REJECTED | Rejected | `danger-fg` / `danger-bg` | `circle-x` |
| ESCALATED | Escalated, not sent | `attention-fg` / `attention-bg` | `circle-arrow-up` |

- DESIGN.md's "Timed out" state is not used. A timeout always ends in ESCALATED, never in a separate state. The Approvals tabs become Pending · Approved · Rejected · Escalated.
- "Approved, saved to outbox" replaces "Approved and sent" while v1 writes to an outbox and sends nothing (FR-18, section 12).

## Reopened M1–M3 choices (2026-12-02)

| Topic | Status | Choice | Reason |
|---|---|---|---|
| Stop point of the reopened run | settled (owner) | Reopened M1, M2 and M3 are built in one run, offline first; the real Claude calls (M1 smoke, daycare configs 1–3) come last, after a budget approval; then tag `m4-baseline` | Owner request: catch up to the v0.1 progress under v0.2, with paid calls at the end |
| Testkit dependency | settled (owner) | enrollcheck-plugin-testkit depends on enrollcheck-core as well as the plugin API (SPEC section 11 lists only plugin-api). The run-one-packet harness and the rule engine are the core's. Plugin tests use only testkit types (`PluginTestKit`, `RuleCheck`, `FoundIssue`, `PacketRun`), and `PluginBoundaryRules` forbids any `org.enrollcheck.core..` use in plugin main and test classes. The plugin-standalone CI job therefore installs the core too | A testkit that cannot run the core could not offer the harness SPEC asks for |
| Plugin API packages | settled (M1-1) | `core.spi` → `org.enrollcheck.api`; Document, Page, Evidence, FindingType, Packet → `org.enrollcheck.api.model`; RequirementsException → `org.enrollcheck.api`; RequirementsLoader → `org.enrollcheck.api.internal` (reached through `RequirementSet.fromYaml`). Version 1.0.0, set in the api pom and in the BOM | Staff-engineer review of the plan. The standard-check vocabulary (`RequirementsLoader.CHECK_KINDS` and their parameters) now lives in the api, so a new check kind is a minor api release (PX-04) |
| Core test fake | settled (M1-1) | Core keeps its own test `FakeLlmClient`; the deterministic `OfflineLlmClient` moved from the CLI to `core.llm` (the CLI, the web app and the testkit use it) | A core test dependency on the testkit would be a cycle |
| Samples | settled (M1-1) | `samples/daycare` → `plugin-daycare-ma/samples`, `samples/stub` → `plugin-stub/samples` | PX-02: plugin assets live in the plugin. `PluginExtraction` (testkit) fails on a parent pom or a `../` path in a plugin module |
| Testkit fake LLM | default for now | The testkit offers `reviewOffline` (the fixed `OfflineLlmClient`: no extraction, no LLM findings), not yet a fake a plugin test can script. A scriptable one comes when a plugin test needs LLM-proposed findings through the pre-check and Judge (M4 at the latest) | SPEC section 11 lists a fake LLM; no plugin test needs a scripted one yet |
| DaycareRetrievalIT | settled (M1-1) | Moved to enrollcheck-cli | It needs the core's Neo4j store and both plugins |
| AuditRows and StatusMapping | default for now | Stay in the CLI until the web audit log needs them (reopened M3), then move to core | They depend on the CLI's HTML helpers, and the DESIGN.md they mirror is being rewritten (notion, D14) |
| Plugin API 1.1.0 | settled (M1-2) | Additive minor release: `RequirementSet.displayName` and `applicantFields` (`ApplicantField`: id, label, type text/date/choice/email, required, options), both optional in requirements.yaml (display name defaults to the plugin id); `CandidateFinding.summary` (optional; the core writes one from the finding type and the document type label). The 1.0 constructors are kept, so compiled plugins and plugin source that calls constructors still work. Limit: a plugin that destructures these records with record patterns, or relies on their `equals`, sees the new components | No plugin in the repo destructures them. FR-10's summary is required on every `Finding`; a report.json written before it loads with summary = description |
| Frontend ownership | settled (owner, 2026-12-02) | Another session builds the staff frontend (`frontend/`: React, mock API client, design sync, domain-word check, Playwright). This run doesn't touch `frontend/`. It builds the backend of reopened M1–M3 to that frontend's `src/api/types.ts`, and adds the Maven frontend build and the CI job once `frontend/` is committed. M1's browser criterion (and M2/M3's screens) are met when that frontend talks to this API | Avoids two frontends and merge conflicts in `frontend/` |
| Untagged documents (UI-03) | settled (M2-2) | plugin-api 1.2.0 (additive): `Document.UNTAGGED` is a reserved declared type. `PacketFacts.documentsOfType` counts an untagged document as the type the Reviewer recorded for it; a declared type always wins. The supervisor accepts untagged documents, and the web leaves a file untagged when staff choose no type. Limit: the graph (`missing_documents`) is loaded before extraction, so it still sees untagged documents as untagged | Staff may not know every document's type; the checks, not the graph, decide the findings |
| Live progress (UI-04) | settled (M2-2) | `SubmitPacket` takes an optional progress listener (`ActorRef<TrajectoryEvent>`). The session's TrajectoryLogger tells it each event after writing it, fire-and-forget. The web maps events to plain phases that only move forward (READING, LOOKING_UP, CHECKING, DOUBLE_CHECKING, PREPARING, DONE, FAILED) and pushes them as server-sent events on `GET /api/packets/{id}/events`; the stream ends after DONE or FAILED | Domain-free and non-blocking: no polling of files, and a slow browser never holds up a session |
| FR-11 as a Reviewer tool | settled (M2-1) | `check_requirement(requirementId)` (applicable requirements only) runs that requirement's standard checks and plugin rules in code on the extracted fields. Each result is logged as RULE_RESULT with `invokedBy: reviewer`, and a repeat call returns the first result. Its findings are code results: the model can't change or drop them. After the Reviewer submits, the session checks every requirement it did not (`invokedBy: session`), so recall never depends on the model calling the tool, and the audit log shows how often it skipped one. A failed proposal still reports the deterministic findings (FR-23). Config 1 runs no rules (D10). The offline `fake` and `truth` clients call the tool for every requirement | Follows SPEC v0.2 FR-11 without making coverage depend on the model; the skip rate is measurable in the real eval |
| D16 | settled (owner, 2026-12-02) | (b) FR-15 holds: only VERIFIED findings go into document requests; marking an unsupported finding reviewed (FR-28) only clears its flag | The approval invariant gets no exception |
| Web stack versions | default for now | Spring Boot 4.1.3 (2026-11-19; the 3.5 line ended in June 2026), frontend-maven-plugin 2.0.2. Spring Boot 4 brings Jackson 3 (`tools.jackson`) next to the core's Jackson 2; they don't clash | Versions at least two weeks old |

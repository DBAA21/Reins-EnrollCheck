# Progress

## Milestones
Milestones are defined in docs/SPEC.md section 11.
- [x] M1 Core skeleton: SPI, protocols, every actor, stub Judge, console approver, stub plugin
- [ ] M2 daycare-ma: requirements, rules, corpus, Neo4j, real Reviewer, labeled packets
- [ ] M3 Judge and approval: code pre-check, Judge with revision loop, approval timers, outbox
- [ ] (after M3) report.html slice (D6)
- [ ] M4 onboarding-ma with no core changes; three-way eval on both plugins; demo

## Log
<!-- Newest first. One entry per slice:
### YYYY-MM-DD — M<n> short title
- Done:
- Evidence (commands + results):
- Left / known issues:
- Tried but didn't work:
- Next:
-->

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

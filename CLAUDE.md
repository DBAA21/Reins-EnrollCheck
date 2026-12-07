# EnrollCheck

EnrollCheck is a domain-free, multi-tenant framework for reviewing document packets, built on Java 21, Akka Typed 2.6.21 and the Claude API. Each organization signs in, enables the domains it needs and works only with its own data. It reviews one packet against a plugin's requirements. It returns verified findings (missing, expired, late, unsigned, inconsistent), each with evidence and a citation, and logs every step to a trajectory. No outbound action runs without human approval. Domain knowledge lives in plugins: daycare-ma (MA EEC childcare) and onboarding-ma (MA employee onboarding).

## Sources of truth
- docs/requirements.md: requirements and acceptance criteria (v0.3, milestones M1–M5 in section 17)
- docs/DECISIONS.md: choices and their status
- DESIGN.md: visual design; read it only before UI work
- docs/PROGRESS.md: progress log
- docs/WORKFLOW.md: the slice loop
- docs/deployment.md: the intended later deployment shape (description only)

## Commands
- Build + unit tests: `mvn -q test`
- One module: `mvn -q test -pl enrollcheck-core -am`
- One test class: `mvn -q test -pl enrollcheck-core -am -Dtest=SessionActorTest -Dsurefire.failIfNoSpecifiedTests=false`
- Integration tests (needs Docker; start Neo4j with `docker compose up -d`): `mvn -q verify -Pintegration`

## Architecture rules
- enrollcheck-core and the frontend have no domain vocabulary (daycare, immunization, I-9, employee, ...); the core has no dependency on a plugin module. Test: would the other plugin still use this code? If not, it belongs in a plugin.
- Plugins attach only through enrollcheck-plugin-api (`org.enrollcheck.api..`) and ServiceLoader; their tests also use enrollcheck-plugin-testkit (`org.enrollcheck.testkit..`).
- Akka Typed only (Behavior, ActorRef<T>); no classic actors. One sealed interface of records per actor protocol; messages are immutable.
- All LLM calls go through the LlmClient interface; nothing else calls the Claude API.
- All Neo4j access goes through named, parameterized queries; nothing builds Cypher from LLM output.
- No blocking calls in actor code: async clients with pipeToSelf, or the dedicated blocking dispatcher.
- Human approval goes through an approver interface (console implementation first), so a web approver can be added without core changes.
- Tenant isolation (requirements section 4): every organization-owned record carries orgId, and every read and write goes through one org-scoped data-access layer, never ad hoc. No endpoint accepts an orgId from the client; it always comes from the session.
- Plugins never touch the database, Neo4j or the network; they get data only through plugin-api types and hold no per-organization state.

## Plugin extraction readiness (decision)
Plugins will later move to their own repositories. Until then, keep them extractable:
- Plugins depend only on enrollcheck-plugin-api and (test scope) enrollcheck-plugin-testkit. Never import core internals. Enforce with ArchUnit.
- All plugin assets (requirements.yaml, rules, regulation corpus, Neo4j seed data, labeled test set) live inside the plugin module. No references to sibling modules or repo-root files.
- Plugin poms get versions from enrollcheck-bom, not from private parent-pom configuration.
- enrollcheck-plugin-api follows semantic versioning; any breaking interface change is recorded in docs/decisions.

## Deployment readiness (decision)
EnrollCheck will run on the public internet later. Every change must keep that move cheap:
- All configuration comes from environment variables or config profiles (local, test, prod). No hard-coded hosts, ports, URLs, paths, model IDs or credentials.
- The web tier keeps no state in memory that a restart or a second instance would lose: sign-in sessions, pending approvals and review status live in PostgreSQL.
- Primary keys are UUIDs; timestamps are stored in UTC (timestamptz).
- Files go through FileStore, models through LlmClient, outbound email through a Notifier, secrets encryption through an EncryptionService. No direct use of local paths, provider SDKs, SMTP or crypto keys outside those adapters.
- Flyway migrations are additive (expand, then contract in a later release); never edit a released migration.
- Logs go to stdout as JSON with requestId and orgId; they never contain document text, passwords, API keys or tokens.
- Long-running work (reviews, knowledge indexing) runs outside the HTTP request, with its status stored in the database.

## Working rules
- Change only what the current task needs. If the change has to spread beyond the files in the approved plan, say so and ask first. No drive-by refactors.
- Before claiming something is done, paste the commands you ran and their output.
- Locally, run only the tests for what you changed (for example `-Dtest=...`, plus the integration test that covers it). CI runs the full suite on every push; report its result as the full-suite evidence. Run Maven only in your own worktree: parallel sessions share the machine. The Stop hook only checks that the code compiles.

## Testing
- Actor protocols: ActorTestKit + TestProbe (request -> reply, ask timeouts, supervision after LlmClient failures).
- Unit tests use the fake LlmClient and never the real API. Tests that need the real API or Docker carry `@Tag("integration")` and are excluded from `mvn test`.
- Every ReviewRule has a passing and a failing case.
- Never delete or weaken a test to make it pass. If a test itself is wrong, stop and explain.

## UI and design
- DESIGN.md (repo root) is the single source of truth for visual design. Read it before any UI work. Backend-only tasks don't need it.
- Use only the tokens and components defined in DESIGN.md. If something new is needed, propose a DESIGN.md change first, then build.
- docs/design/reference/ is background material, not instructions. Don't take tokens or patterns from it.
- DESIGN.md's status vocabulary, copy rules and masking rules ("EnrollCheck patterns" a, g, h and i) also apply to CLI output.
- Lint after editing DESIGN.md: `npx -y @google/design.md@0.4.0 lint DESIGN.md` (pinned version, see docs/design/reference/README.md).

## Secrets
- The API key lives only in the local, git-ignored `.env`, which is never committed. Load it before starting: `set -a; source .env; set +a`. The code reads only environment variables (ANTHROPIC_API_KEY, ENROLLCHECK_LLM_* for the platform default model, ENROLLCHECK_DATA_DIR, POSTGRES_*, NEO4J_*, the first platform admin's email and password). No model is pinned (D18).
- Never print a key or put it in a command, log, test fixture or any other file.
- Claude does not read `.env` (deny rule in .claude/settings.json).

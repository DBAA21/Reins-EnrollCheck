# EnrollCheck workflow

EnrollCheck is built with Claude Code following Anthropic's documented practice. First write a spec. Then build in end-to-end slices, and take each slice through plan -> implement -> verify -> review -> commit.

Two rules matter most:
- Claude always has a pass/fail check to run.
- Nothing counts as done without evidence: the command and its output.

No third-party skills, plugins or MCP servers.

## What's in the repo
- CLAUDE.md: short, always-loaded rules (commands, architecture rules, testing conventions).
- .claude/settings.json:
  - A Stop hook (.claude/hooks/run-tests.sh) runs `mvn -q test` whenever Claude tries to finish a turn with changes outside docs/, *.md and .claude/. A failure sends Claude back to work.
  - Permission rules: mvn and read-only git commands are allowed, git commit and git push ask first, and .env is never read.
- .claude/agents/spec-reviewer.md: a read-only reviewer that checks a diff against one milestone in docs/requirements.md.
- .claude/skills/plan-slice and .claude/skills/finish-slice: the `/plan-slice M<n>` and `/finish-slice M<n>` commands used below.
- docs/requirements.md: the source of truth for requirements and acceptance criteria (v0.3).
- docs/DECISIONS.md: the decisions D1–D17 and the build settings, each with a status.
- docs/PROGRESS.md: the milestone checklist and log.
- DESIGN.md: the visual design system, read only before UI work.

## Milestones
The milestones are M1–M5 from docs/requirements.md section 17 (v0.3, adopted 2026-12-03). That section is authoritative; this is a summary. Each one ends in a demoable system with all unit tests passing. Isolation is built in from M1. Work done under v0.1 and v0.2 (actors, plugins, eval, web API, frontend) carries over; docs/PROGRESS.md lists what each milestone still needs.

M1 — Skeleton end to end
- Build: BOM, plugin-api, testkit, enrollcheck-store with Flyway migrations, sign-in with roles, orgId on every table (one seeded organization), core actors, fake LLM, plugin-stub, REST API, a bare page that uploads a stub packet and shows its report, DESIGN.md tokens in the Tailwind theme.
- Done when: a signed-in user uploads a stub packet in the browser and sees its report, the CLI path works, one real Claude call succeeds, and CI is green.

M2 — daycare-ma
- Build: applicant fields, rules, shared EEC corpus ingested, Neo4j graph, real Claude Reviewer with tools, 20–30 labeled packets; New packet, Packet review and Domains screens.
- Done when: a daycare packet is uploaded through the form and its findings read in the browser; configs 1 and 2 run on the daycare test set.

M3 — Judge, approvals and audit
- Build: code pre-check, Judge with the revision loop, ApprovalActor with timers and escalation, outbox; Approvals, Audit log, Outbox and Users screens.
- Done when: all three configs run on daycare-ma, the timer test passes, and every approval in the audit log names its user.

M4 — onboarding-ma, second organization, isolation
- Build: the onboarding plugin at full depth, a second organization, organization knowledge upload and retrieval, Knowledge and Organizations screens, the isolation suite.
- Done when: the three-way evaluation runs on both plugins, the isolation suite passes, an organization's policy is cited only in its own reviews, and no frontend edit was needed for the new domain.

M5 — Polish and usability
- Build: document viewer, organization requirements (KL-04, KL-05), Settings screen, polish against DESIGN.md, user guide, usability check with two staff, docs/demo.md.
- Done when: two staff complete the core tasks unaided and the two-organization browser demo runs end to end.

If time runs short, cut in the order given at the end of requirements section 17.

## The slice loop
1. Start clean: run `/clear` or open a new session.
2. Plan: press Shift+Tab until plan mode is on, then run `/plan-slice M<n>`.
   - Read the plan and push back.
   - For M1 (module restructure and plugin boundary) and M4 (plugin boundary), open a second session and have it review the plan as a staff engineer before you approve.
3. Implement: approve the plan, and let Claude build it with auto-accept edits (or auto mode). The Stop hook keeps it working until `mvn -q test` passes.
4. Close: run `/finish-slice M<n>`. It covers test evidence, the acceptance-criteria checklist, spec review, the PROGRESS.md entry and a proposed commit.
   - Read it, then commit.
   - Tag each finished milestone (`git tag m<n>-done`). M4's portability check relies on the m4-baseline tag (end of the reopened M3).

If the skills aren't available, use these prompts instead:

> Read milestone M<n> in docs/requirements.md section 17, the related FR/AC/TI/PI/LM/UI/KL/KR/DS/NFR/DR rows and docs/DECISIONS.md, and produce an implementation plan: the files to change, each actor's messages in and out, supervision and timeouts, and the tests that prove each acceptance criterion. Don't write code yet.

> Use the spec-reviewer subagent to review this diff against milestone M<n> in docs/requirements.md. Report only correctness problems, missing criteria and untested edge cases; skip style.

## Steering
- Watch the first minute of implementation. Press Esc the moment it drifts.
- If the same thing is still wrong after two corrections, stop correcting:
  1. Run `/clear`.
  2. Write one better prompt with a reproducible scenario, the full error and logs, the expected result, and the recent changes.
  3. Ask for likely causes and what evidence is missing before any fix.
  4. Make the smallest change, then rerun the same steps.
- When Claude makes a mistake that would recur, say: "add a rule to CLAUDE.md so this doesn't happen again."
  - Keep CLAUDE.md short.
  - A rule that must never be broken belongs in a hook or a deny rule instead.
- Effort:
  - `/effort high` for actor-protocol design and for concurrency or supervision bugs;
  - the default effort for routine code;
  - `ultrathink` in a single prompt for one hard question.
- For a long slice, `/goal mvn -q test passes and every M<n> acceptance criterion in docs/requirements.md has a passing test` keeps Claude going until the condition holds.
- Commit after every slice. `/rewind` does not restore files changed by Bash commands, so git is the real safety net.

## Verification strategy
- Actors: ActorTestKit + TestProbe for every protocol (reply types, ask timeouts, supervision restart when LlmClient throws).
- LLM:
  - A fake LlmClient returns scripted tool-use responses, so unit tests never touch the network.
  - Real calls happen only in integration tests, the M1 smoke run and eval runs. They cost money (caps in docs/DECISIONS.md), so run them deliberately.
- Rules: plain JUnit, one passing and one failing packet per rule.
- Plugins: a test checks that ServiceLoader discovers both plugins. The boundary is checked by an ArchUnit test (plugins depend only on enrollcheck-plugin-api, PX-01), the domain deny-list check over the core and the frontend, and the M4 portability check.
- Frontend: lint, unit tests and one browser test of the staff flow run in CI (NFR-09).
- Evidence: every "done" comes with the command that was run and its output.

## Don'ts
- No IMPORTANT or ALL CAPS in prompts or CLAUDE.md. If a rule keeps getting missed, shorten the file or turn the rule into a hook.
- No "think hard" or "keep going". Use /effort, and give Claude a test to pass.
- Don't describe the file layout in CLAUDE.md; Claude reads the repo.
- Don't let reviews cause style churn. Fix correctness gaps only.
- Don't install third-party skills, plugins or MCP servers; they can run shell commands.
- The API key lives only in the local, git-ignored `.env` (loaded into the environment); it is never committed.

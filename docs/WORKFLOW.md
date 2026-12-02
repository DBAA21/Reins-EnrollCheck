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
- .claude/agents/spec-reviewer.md: a read-only reviewer that checks a diff against one milestone in docs/SPEC.md.
- .claude/skills/plan-slice and .claude/skills/finish-slice: the `/plan-slice M<n>` and `/finish-slice M<n>` commands used below.
- docs/SPEC.md: the source of truth for requirements and acceptance criteria.
- docs/DECISIONS.md: the open decisions D1–D12 and the build settings, each with a status.
- docs/PROGRESS.md: the milestone checklist and log.
- DESIGN.md: the visual design system, read only before UI work.

## Milestones
The milestones are M1–M4 from docs/SPEC.md section 11. That section is authoritative; this is a summary. Each one ends in a demoable system with all unit tests passing.

M1 — Core skeleton
- Build: plugin SPI, message protocols, every actor, a stub Judge that verifies everything, a console approver, and a stub plugin with one rule. Maven multi-module project; Surefire excludes `@Tag("integration")`, and the `integration` profile runs those tests.
- Done when: review runs a stub packet end to end with the fake LLM and with one real Claude call, writes report.json and a trajectory, and CI is green. The real call is a manual smoke run plus an integration test, never part of CI (docs/DECISIONS.md).

M2 — daycare-ma
- Build: requirements.yaml, rules, EEC corpus ingested, Neo4j graph and vector index, a real Claude Reviewer with tools, 20–30 labeled packets.
- Done when: configs 1 and 2 run on the full daycare test set and summary.md is produced.

M3 — Judge and approval
- Build: the code pre-check, the real JudgeActor with the revision loop, ApprovalActor with reminder and escalation timers, the outbox executor.
- Done when: all three configs run on daycare-ma, the approval timer test passes, and no trajectory shows an unapproved execution.

After M3 — report.html (small slice, D6)
- Build: a static report.html rendered from report.json and the trajectory, using DESIGN.md tokens. Approvals stay in the CLI.

M4 — onboarding-ma
- Build: the second plugin at the same depth as daycare-ma, added without core changes.
- Done when: the three-way evaluation runs on both plugins, docs/core-changes.md is empty or every entry is explained, and the demo script runs end to end.
- Portability check: `git diff --stat m3-done..HEAD -- enrollcheck-core` is empty, or every change is listed in docs/core-changes.md with its reason. A core change is a finding about the abstraction, not something to hide.

If time runs short, cut in the order given at the end of SPEC section 11.

## The slice loop
1. Start clean: run `/clear` or open a new session.
2. Plan: press Shift+Tab until plan mode is on, then run `/plan-slice M<n>`.
   - Read the plan and push back.
   - For M1 (message protocols) and M4 (plugin boundary), open a second session and have it review the plan as a staff engineer before you approve.
3. Implement: approve the plan, and let Claude build it with auto-accept edits (or auto mode). The Stop hook keeps it working until `mvn -q test` passes.
4. Close: run `/finish-slice M<n>`. It covers test evidence, the acceptance-criteria checklist, spec review, the PROGRESS.md entry and a proposed commit.
   - Read it, then commit.
   - Tag each finished milestone (`git tag m<n>-done`). M4's portability check relies on the m3-done tag.

If the skills aren't available, use these prompts instead:

> Read milestone M<n> in docs/SPEC.md section 11, the related FR/NFR/KR rows and docs/DECISIONS.md, and produce an implementation plan: the files to change, each actor's messages in and out, supervision and timeouts, and the tests that prove each acceptance criterion. Don't write code yet.

> Use the spec-reviewer subagent to review this diff against milestone M<n> in docs/SPEC.md. Report only correctness problems, missing criteria and untested edge cases; skip style.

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
- For a long slice, `/goal mvn -q test passes and every M<n> acceptance criterion in docs/SPEC.md has a passing test` keeps Claude going until the condition holds.
- Commit after every slice. `/rewind` does not restore files changed by Bash commands, so git is the real safety net.

## Verification strategy
- Actors: ActorTestKit + TestProbe for every protocol (reply types, ask timeouts, supervision restart when LlmClient throws).
- LLM:
  - A fake LlmClient returns scripted tool-use responses, so unit tests never touch the network.
  - Real calls happen only in integration tests, the M1 smoke run and eval runs. They cost money (caps in docs/DECISIONS.md), so run them deliberately.
- Rules: plain JUnit, one passing and one failing packet per rule.
- Plugins: a test checks that ServiceLoader discovers both plugins. The core boundary is checked by an ArchUnit test, the domain deny-list check, and the M4 portability check.
- Evidence: every "done" comes with the command that was run and its output.

## Don'ts
- No IMPORTANT or ALL CAPS in prompts or CLAUDE.md. If a rule keeps getting missed, shorten the file or turn the rule into a hook.
- No "think hard" or "keep going". Use /effort, and give Claude a test to pass.
- Don't describe the file layout in CLAUDE.md; Claude reads the repo.
- Don't let reviews cause style churn. Fix correctness gaps only.
- Don't install third-party skills, plugins or MCP servers; they can run shell commands.
- The API key lives only in the local, git-ignored `.env` (loaded into the environment); it is never committed.

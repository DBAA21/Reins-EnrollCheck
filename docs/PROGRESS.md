# Progress

## Milestones
Milestones are defined in docs/SPEC.md section 11.
- [ ] M1 Core skeleton: SPI, protocols, every actor, stub Judge, console approver, stub plugin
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

---
name: finish-slice
description: Close out a milestone slice (M1–M5): test evidence, acceptance-criteria check, spec review, progress log and a proposed commit. Runs only when I type /finish-slice <milestone>.
disable-model-invocation: true
argument-hint: <milestone, e.g. M1>
---
Close out milestone $ARGUMENTS.

1. Run `mvn -q test`. If the milestone touches Neo4j or the real Claude API, also run `mvn -q verify -Pintegration`. Paste each exact command and its output (the last 40 lines if long). If anything fails, fix it first. Never delete or weaken a test to make it pass.
2. For each acceptance criterion of $ARGUMENTS in docs/requirements.md (section 16), name the test or command that proves it. Say plainly which tests actually ran and what is still unverified. A criterion without evidence is NOT DONE.
3. Run `git diff --stat` and `git diff`. Then run the spec-reviewer subagent with milestone $ARGUMENTS on the diff. Fix what it finds that affects correctness; ignore style.
4. Add an entry at the top of the Log in docs/PROGRESS.md with:
   - date and milestone;
   - what was done;
   - evidence (commands and results);
   - what's left and known issues;
   - approaches that did not work;
   - next step.
   Tick the milestone only if every criterion has evidence.
5. Show `git status` and propose a Conventional Commits message. Commit only after I confirm, and never push. If the milestone is complete, also propose `git tag m<n>-done`.

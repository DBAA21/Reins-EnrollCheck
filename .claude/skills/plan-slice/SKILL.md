---
name: plan-slice
description: Plan one milestone slice (M1–M5) from docs/requirements.md without writing code. Runs only when I type /plan-slice <milestone>, ideally in plan mode.
disable-model-invocation: true
argument-hint: <milestone, e.g. M1>
---
Plan milestone $ARGUMENTS. If no milestone was given, use the first unchecked milestone in docs/PROGRESS.md.

1. Read:
   - milestone $ARGUMENTS in docs/requirements.md section 17, and every FR/AC/TI/PI/LM/UI/KL/KR/DS/NFR/DR row and section it depends on;
   - docs/DECISIONS.md;
   - the last entries of docs/PROGRESS.md, including known issues;
   - the code the milestone touches.
2. Write a plan. Do not write or edit code. The plan has:
   - the files to create or change;
   - for each actor: its protocol (messages in and replies or events out, as a sealed interface of records) and its phase Behaviors;
   - supervision and timeout behavior: which failures restart or stop, ask timeouts and their config keys, and what each timeout becomes (an ERROR event, a FAILED report, never an approval);
   - for each acceptance criterion: the test that proves it, by class and method name, and what it asserts;
   - what is deliberately left for later, and in which milestone;
   - open questions.
3. Keep the slice end-to-end: when it's done, the system runs and `mvn -q test` passes.
4. Ask about anything ambiguous instead of assuming, then wait for my approval.

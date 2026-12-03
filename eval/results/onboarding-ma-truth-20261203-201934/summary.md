# Evaluation: onboarding-ma

- Run: `onboarding-ma-truth-20261203-201934`, started 2026-12-03T20:19:37.085855Z
- LLM client: `truth`, model `offline-truth`, effort `medium`
- Knowledge store: `memory`; config hash: `be26d2ad9533`
- Test set: `plugin-onboarding-ma/testset`, 25 packets
- Note: offline truth client: perfect field extraction and no LLM findings, so config 2 measures the rules and labels; config 1 reports nothing; config 3 adds the code pre-check, and its offline Judge verifies whatever passes it. Not a Claude result.
- Config 3 counts VERIFIED findings; configs 1 and 2 count every reported finding. Config 3's UNVERIFIED findings (still rejected after the revision rounds) are counted separately.
- Unapproved executions (NFR-01, audit of every trajectory): 0 in 75 trajectories

## Headline: test split (20 packets)

| Config | Packets | Not completed | Expected | Reported | Matched | Precision | Recall | Unsupported rate | Mean time (s) | Max time (s) | Tokens per packet | Cost (USD) | Unverified |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 1 · LLM only | 20 | 0 | 21 | 0 | 0 | n/a | 0.00 | n/a | 0.00 | 0.00 | 0 | 0.0000 | n/a |
| 2 · LLM + RAG + graph | 20 | 0 | 21 | 21 | 20 | 0.95 | 0.95 | 0.00 | 0.00 | 0.01 | 0 | 0.0000 | n/a |
| 3 · Full system | 20 | 0 | 21 | 21 | 20 | 0.95 | 0.95 | 0.00 | 0.00 | 0.00 | 0 | 0.0000 | 0 |

## Per finding type: test split

| Config | Type | Expected | Reported | Matched | Precision | Recall |
|---|---|---:|---:|---:|---:|---:|
| 1 · LLM only | MISSING | 5 | 0 | 0 | n/a | 0.00 |
| 1 · LLM only | UNSIGNED | 7 | 0 | 0 | n/a | 0.00 |
| 1 · LLM only | INCONSISTENT | 4 | 0 | 0 | n/a | 0.00 |
| 1 · LLM only | LATE | 5 | 0 | 0 | n/a | 0.00 |
| 2 · LLM + RAG + graph | MISSING | 5 | 5 | 4 | 0.80 | 0.80 |
| 2 · LLM + RAG + graph | UNSIGNED | 7 | 7 | 7 | 1.00 | 1.00 |
| 2 · LLM + RAG + graph | INCONSISTENT | 4 | 4 | 4 | 1.00 | 1.00 |
| 2 · LLM + RAG + graph | LATE | 5 | 5 | 5 | 1.00 | 1.00 |
| 3 · Full system | MISSING | 5 | 5 | 4 | 0.80 | 0.80 |
| 3 · Full system | UNSIGNED | 7 | 7 | 7 | 1.00 | 1.00 |
| 3 · Full system | INCONSISTENT | 4 | 4 | 4 | 1.00 | 1.00 |
| 3 · Full system | LATE | 5 | 5 | 5 | 1.00 | 1.00 |

## Dev split (5 packets, not a headline result)

| Config | Packets | Not completed | Expected | Reported | Matched | Precision | Recall | Unsupported rate | Mean time (s) | Max time (s) | Tokens per packet | Cost (USD) | Unverified |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 1 · LLM only | 5 | 0 | 6 | 0 | 0 | n/a | 0.00 | n/a | 0.05 | 0.06 | 0 | 0.0000 | n/a |
| 2 · LLM + RAG + graph | 5 | 0 | 6 | 6 | 6 | 1.00 | 1.00 | 0.00 | 0.02 | 0.02 | 0 | 0.0000 | n/a |
| 3 · Full system | 5 | 0 | 6 | 6 | 6 | 1.00 | 1.00 | 0.00 | 0.01 | 0.01 | 0 | 0.0000 | 0 |

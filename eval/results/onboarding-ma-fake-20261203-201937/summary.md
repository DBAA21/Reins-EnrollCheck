# Evaluation: onboarding-ma

- Run: `onboarding-ma-fake-20261203-201937`, started 2026-12-03T20:19:40.243308Z
- LLM client: `fake`, model `offline-fake`, effort `medium`
- Knowledge store: `memory`; config hash: `64e3e5ba4973`
- Test set: `plugin-onboarding-ma/testset`, 25 packets
- Note: offline fake client: no field values and no LLM findings, and an offline Judge that verifies whatever passes the code pre-check; this measures the pipeline only.
- Config 3 counts VERIFIED findings; configs 1 and 2 count every reported finding. Config 3's UNVERIFIED findings (still rejected after the revision rounds) are counted separately.
- Unapproved executions (NFR-01, audit of every trajectory): 0 in 75 trajectories

## Headline: test split (20 packets)

| Config | Packets | Not completed | Expected | Reported | Matched | Precision | Recall | Unsupported rate | Mean time (s) | Max time (s) | Tokens per packet | Cost (USD) | Unverified |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 1 · LLM only | 20 | 0 | 21 | 0 | 0 | n/a | 0.00 | n/a | 0.00 | 0.00 | 0 | 0.0000 | n/a |
| 2 · LLM + RAG + graph | 20 | 0 | 21 | 5 | 4 | 0.80 | 0.19 | 0.00 | 0.00 | 0.01 | 0 | 0.0000 | n/a |
| 3 · Full system | 20 | 0 | 21 | 5 | 4 | 0.80 | 0.19 | 0.00 | 0.00 | 0.00 | 0 | 0.0000 | 0 |

## Per finding type: test split

| Config | Type | Expected | Reported | Matched | Precision | Recall |
|---|---|---:|---:|---:|---:|---:|
| 1 · LLM only | MISSING | 5 | 0 | 0 | n/a | 0.00 |
| 1 · LLM only | UNSIGNED | 7 | 0 | 0 | n/a | 0.00 |
| 1 · LLM only | INCONSISTENT | 4 | 0 | 0 | n/a | 0.00 |
| 1 · LLM only | LATE | 5 | 0 | 0 | n/a | 0.00 |
| 2 · LLM + RAG + graph | MISSING | 5 | 5 | 4 | 0.80 | 0.80 |
| 2 · LLM + RAG + graph | UNSIGNED | 7 | 0 | 0 | n/a | 0.00 |
| 2 · LLM + RAG + graph | INCONSISTENT | 4 | 0 | 0 | n/a | 0.00 |
| 2 · LLM + RAG + graph | LATE | 5 | 0 | 0 | n/a | 0.00 |
| 3 · Full system | MISSING | 5 | 5 | 4 | 0.80 | 0.80 |
| 3 · Full system | UNSIGNED | 7 | 0 | 0 | n/a | 0.00 |
| 3 · Full system | INCONSISTENT | 4 | 0 | 0 | n/a | 0.00 |
| 3 · Full system | LATE | 5 | 0 | 0 | n/a | 0.00 |

## Dev split (5 packets, not a headline result)

| Config | Packets | Not completed | Expected | Reported | Matched | Precision | Recall | Unsupported rate | Mean time (s) | Max time (s) | Tokens per packet | Cost (USD) | Unverified |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 1 · LLM only | 5 | 0 | 6 | 0 | 0 | n/a | 0.00 | n/a | 0.04 | 0.05 | 0 | 0.0000 | n/a |
| 2 · LLM + RAG + graph | 5 | 0 | 6 | 2 | 2 | 1.00 | 0.33 | 0.00 | 0.01 | 0.01 | 0 | 0.0000 | n/a |
| 3 · Full system | 5 | 0 | 6 | 2 | 2 | 1.00 | 0.33 | 0.00 | 0.01 | 0.01 | 0 | 0.0000 | 0 |

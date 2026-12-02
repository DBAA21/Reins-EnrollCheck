# Evaluation: daycare-ma

- Run: `daycare-ma-fake-20261202-182620`, started 2026-12-02T18:26:23.116064Z
- LLM client: `fake`, model `offline-fake`, effort `medium`
- Knowledge store: `memory`; config hash: `64e3e5ba4973`
- Test set: `plugin-daycare-ma/testset`, 25 packets
- Note: offline fake client: no field values and no LLM findings, and an offline Judge that verifies whatever passes the code pre-check; this measures the pipeline only.
- Config 3 counts VERIFIED findings; configs 1 and 2 count every reported finding. Config 3's UNVERIFIED findings (still rejected after the revision rounds) are counted separately.
- Unapproved executions (NFR-01, audit of every trajectory): 0 in 75 trajectories

## Headline: test split (20 packets)

| Config | Packets | Not completed | Expected | Reported | Matched | Precision | Recall | Unsupported rate | Mean time (s) | Max time (s) | Tokens per packet | Cost (USD) | Unverified |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 1 · LLM only | 20 | 0 | 18 | 0 | 0 | n/a | 0.00 | n/a | 0.01 | 0.05 | 0 | 0.0000 | n/a |
| 2 · LLM + RAG + graph | 20 | 0 | 18 | 5 | 4 | 0.80 | 0.22 | 0.00 | 0.00 | 0.01 | 0 | 0.0000 | n/a |
| 3 · Full system | 20 | 0 | 18 | 5 | 4 | 0.80 | 0.22 | 0.00 | 0.00 | 0.01 | 0 | 0.0000 | 0 |

## Per finding type: test split

| Config | Type | Expected | Reported | Matched | Precision | Recall |
|---|---|---:|---:|---:|---:|---:|
| 1 · LLM only | MISSING | 6 | 0 | 0 | n/a | 0.00 |
| 1 · LLM only | EXPIRED | 5 | 0 | 0 | n/a | 0.00 |
| 1 · LLM only | UNSIGNED | 3 | 0 | 0 | n/a | 0.00 |
| 1 · LLM only | INCONSISTENT | 4 | 0 | 0 | n/a | 0.00 |
| 2 · LLM + RAG + graph | MISSING | 6 | 5 | 4 | 0.80 | 0.67 |
| 2 · LLM + RAG + graph | EXPIRED | 5 | 0 | 0 | n/a | 0.00 |
| 2 · LLM + RAG + graph | UNSIGNED | 3 | 0 | 0 | n/a | 0.00 |
| 2 · LLM + RAG + graph | INCONSISTENT | 4 | 0 | 0 | n/a | 0.00 |
| 3 · Full system | MISSING | 6 | 5 | 4 | 0.80 | 0.67 |
| 3 · Full system | EXPIRED | 5 | 0 | 0 | n/a | 0.00 |
| 3 · Full system | UNSIGNED | 3 | 0 | 0 | n/a | 0.00 |
| 3 · Full system | INCONSISTENT | 4 | 0 | 0 | n/a | 0.00 |

## Dev split (5 packets, not a headline result)

| Config | Packets | Not completed | Expected | Reported | Matched | Precision | Recall | Unsupported rate | Mean time (s) | Max time (s) | Tokens per packet | Cost (USD) | Unverified |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 1 · LLM only | 5 | 0 | 3 | 0 | 0 | n/a | 0.00 | n/a | 0.02 | 0.05 | 0 | 0.0000 | n/a |
| 2 · LLM + RAG + graph | 5 | 0 | 3 | 0 | 0 | n/a | 0.00 | n/a | 0.01 | 0.01 | 0 | 0.0000 | n/a |
| 3 · Full system | 5 | 0 | 3 | 0 | 0 | n/a | 0.00 | n/a | 0.00 | 0.00 | 0 | 0.0000 | 0 |

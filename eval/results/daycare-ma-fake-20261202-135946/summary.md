# Evaluation: daycare-ma

- Run: `daycare-ma-fake-20261202-135946`, started 2026-12-02T13:59:47.155058Z
- LLM client: `fake`, model `offline-fake`, effort `medium`
- Knowledge store: `memory`; config hash: `525508948aeb`
- Test set: `plugin-daycare-ma/testset`, 25 packets
- Note: offline fake client: no field values and no LLM findings; this measures the pipeline only.
- Config 3 counts VERIFIED findings; configs 1 and 2 count every reported finding.

## Headline: test split (20 packets)

| Config | Packets | Not completed | Expected | Reported | Matched | Precision | Recall | Unsupported rate | Mean time (s) | Max time (s) | Tokens per packet | Cost (USD) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 1 · LLM only | 20 | 0 | 18 | 0 | 0 | n/a | 0.00 | n/a | 0.00 | 0.04 | 0 | 0.0000 |
| 2 · LLM + RAG + graph | 20 | 0 | 18 | 5 | 4 | 0.80 | 0.22 | 0.00 | 0.00 | 0.01 | 0 | 0.0000 |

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

## Dev split (5 packets, not a headline result)

| Config | Packets | Not completed | Expected | Reported | Matched | Precision | Recall | Unsupported rate | Mean time (s) | Max time (s) | Tokens per packet | Cost (USD) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 1 · LLM only | 5 | 0 | 3 | 0 | 0 | n/a | 0.00 | n/a | 0.01 | 0.04 | 0 | 0.0000 |
| 2 · LLM + RAG + graph | 5 | 0 | 3 | 0 | 0 | n/a | 0.00 | n/a | 0.01 | 0.02 | 0 | 0.0000 |

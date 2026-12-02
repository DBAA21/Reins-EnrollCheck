# Evaluation: daycare-ma

- Run: `daycare-ma-truth-20261202-135946`, started 2026-12-02T13:59:46.533956Z
- LLM client: `truth`, model `offline-truth`, effort `medium`
- Knowledge store: `memory`; config hash: `5d2f8131303d`
- Test set: `plugin-daycare-ma/testset`, 25 packets
- Note: offline truth client: perfect field extraction and no LLM findings, so config 2 measures the rules and labels; config 1 reports nothing. Not a Claude result.
- Config 3 counts VERIFIED findings; configs 1 and 2 count every reported finding.

## Headline: test split (20 packets)

| Config | Packets | Not completed | Expected | Reported | Matched | Precision | Recall | Unsupported rate | Mean time (s) | Max time (s) | Tokens per packet | Cost (USD) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 1 · LLM only | 20 | 0 | 18 | 0 | 0 | n/a | 0.00 | n/a | 0.01 | 0.05 | 0 | 0.0000 |
| 2 · LLM + RAG + graph | 20 | 0 | 18 | 17 | 16 | 0.94 | 0.89 | 0.00 | 0.01 | 0.04 | 0 | 0.0000 |

## Per finding type: test split

| Config | Type | Expected | Reported | Matched | Precision | Recall |
|---|---|---:|---:|---:|---:|---:|
| 1 · LLM only | MISSING | 6 | 0 | 0 | n/a | 0.00 |
| 1 · LLM only | EXPIRED | 5 | 0 | 0 | n/a | 0.00 |
| 1 · LLM only | UNSIGNED | 3 | 0 | 0 | n/a | 0.00 |
| 1 · LLM only | INCONSISTENT | 4 | 0 | 0 | n/a | 0.00 |
| 2 · LLM + RAG + graph | MISSING | 6 | 6 | 5 | 0.83 | 0.83 |
| 2 · LLM + RAG + graph | EXPIRED | 5 | 5 | 5 | 1.00 | 1.00 |
| 2 · LLM + RAG + graph | UNSIGNED | 3 | 3 | 3 | 1.00 | 1.00 |
| 2 · LLM + RAG + graph | INCONSISTENT | 4 | 3 | 3 | 1.00 | 0.75 |

## Dev split (5 packets, not a headline result)

| Config | Packets | Not completed | Expected | Reported | Matched | Precision | Recall | Unsupported rate | Mean time (s) | Max time (s) | Tokens per packet | Cost (USD) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 1 · LLM only | 5 | 0 | 3 | 0 | 0 | n/a | 0.00 | n/a | 0.02 | 0.05 | 0 | 0.0000 |
| 2 · LLM + RAG + graph | 5 | 0 | 3 | 3 | 3 | 1.00 | 1.00 | 0.00 | 0.02 | 0.04 | 0 | 0.0000 |

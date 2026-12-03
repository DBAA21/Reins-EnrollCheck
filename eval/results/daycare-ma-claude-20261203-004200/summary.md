# Evaluation: daycare-ma

- Run: `daycare-ma-claude-20261203-004200`, started 2026-12-03T00:48:51.641083Z
- LLM client: `claude`, model `claude-opus-5-5`, effort `medium`
- Knowledge store: `memory`; config hash: `744bca318e67`
- Test set: `plugin-daycare-ma/testset`, 20 packets
- Config 3 counts VERIFIED findings; configs 1 and 2 count every reported finding. Config 3's UNVERIFIED findings (still rejected after the revision rounds) are counted separately.
- Unapproved executions (NFR-01, audit of every trajectory): 0 in 60 trajectories

## Headline: test split (20 packets)

| Config | Packets | Not completed | Expected | Reported | Matched | Precision | Recall | Unsupported rate | Mean time (s) | Max time (s) | Tokens per packet | Cost (USD) | Unverified |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 1 · LLM only | 20 | 0 | 18 | 15 | 14 | 0.93 | 0.78 | 0.00 | 5.23 | 11.50 | 3038 | 0.4251 | n/a |
| 2 · LLM + RAG + graph | 20 | 0 | 18 | 19 | 16 | 0.84 | 0.89 | 0.00 | 16.50 | 21.48 | 10372 | 1.5357 | n/a |
| 3 · Full system | 20 | 0 | 18 | 16 | 14 | 0.88 | 0.78 | 0.00 | 20.05 | 27.85 | 14344 | 1.9663 | 3 |

## Per finding type: test split

| Config | Type | Expected | Reported | Matched | Precision | Recall |
|---|---|---:|---:|---:|---:|---:|
| 1 · LLM only | MISSING | 6 | 6 | 6 | 1.00 | 1.00 |
| 1 · LLM only | EXPIRED | 5 | 2 | 2 | 1.00 | 0.40 |
| 1 · LLM only | UNSIGNED | 3 | 3 | 3 | 1.00 | 1.00 |
| 1 · LLM only | INCONSISTENT | 4 | 4 | 3 | 0.75 | 0.75 |
| 2 · LLM + RAG + graph | MISSING | 6 | 6 | 5 | 0.83 | 0.83 |
| 2 · LLM + RAG + graph | EXPIRED | 5 | 5 | 5 | 1.00 | 1.00 |
| 2 · LLM + RAG + graph | UNSIGNED | 3 | 3 | 3 | 1.00 | 1.00 |
| 2 · LLM + RAG + graph | INCONSISTENT | 4 | 5 | 3 | 0.60 | 0.75 |
| 3 · Full system | MISSING | 6 | 5 | 5 | 1.00 | 0.83 |
| 3 · Full system | EXPIRED | 5 | 3 | 3 | 1.00 | 0.60 |
| 3 · Full system | UNSIGNED | 3 | 3 | 3 | 1.00 | 1.00 |
| 3 · Full system | INCONSISTENT | 4 | 5 | 3 | 0.60 | 0.75 |

# Evaluation: daycare-ma

- Run: `daycare-ma-claude-20261202-172401`, started 2026-12-02T17:25:00.884313Z
- LLM client: `claude`, model `claude-opus-5-5`, effort `medium`
- Knowledge store: `memory`; config hash: `38f991fbd48b`
- Test set: `plugin-daycare-ma/testset`, 5 packets
- Config 3 counts VERIFIED findings; configs 1 and 2 count every reported finding.

## Headline: test split (0 packets)

| Config | Packets | Not completed | Expected | Reported | Matched | Precision | Recall | Unsupported rate | Mean time (s) | Max time (s) | Tokens per packet | Cost (USD) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|

## Per finding type: test split

| Config | Type | Expected | Reported | Matched | Precision | Recall |
|---|---|---:|---:|---:|---:|---:|

## Dev split (5 packets, not a headline result)

| Config | Packets | Not completed | Expected | Reported | Matched | Precision | Recall | Unsupported rate | Mean time (s) | Max time (s) | Tokens per packet | Cost (USD) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 1 · LLM only | 5 | 0 | 3 | 3 | 3 | 1.00 | 1.00 | 0.00 | 5.07 | 6.17 | 3075 | 0.1065 |
| 2 · LLM + RAG + graph | 5 | 0 | 3 | 3 | 3 | 1.00 | 1.00 | 0.00 | 16.54 | 18.74 | 10037 | 0.3783 |

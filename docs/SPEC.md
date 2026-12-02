# EnrollCheck — Requirements Specification (v0.1)

2026-12-01 · Weihong Lian

## 1. Purpose and scope

EnrollCheck reviews one enrollment packet against a domain's requirements and returns verified, cited findings. No outbound action runs without human approval.

It is a domain-free framework on Akka Typed (Java), with Claude as the reasoning engine. All domain knowledge lives in plugins. Two plugins ship at equal depth: daycare-ma (Massachusetts EEC childcare enrollment) and onboarding-ma (Massachusetts employee onboarding).

| Role | What they do |
| --- | --- |
| Staff reviewer | Submits a packet, reads findings, approves or rejects proposed actions |
| Plugin author | Adds a domain by writing a plugin, with no core change |
| Evaluator | Runs the evaluation harness and reads the metrics |

The project succeeds when:

- The three-configuration evaluation runs end to end on both plugins and reports all four metrics.
- onboarding-ma is added with zero core changes, or every change is logged with a reason.
- The live demo reviews a childcare packet, shows approval and the audit trail, then reviews an onboarding packet with no code change.
- No trajectory contains an executed action without a prior approval.

## 2. Core concepts

The core speaks only in generic terms. Words like child, employee or immunization appear only inside plugins.

| Term | Meaning | Key fields |
| --- | --- | --- |
| Packet | One applicant's documents plus a manifest | packetId, pluginId, applicant attributes, asOfDate, documents |
| Document | One file in a packet | documentId, declared type, file path, text per page |
| Requirement | A condition a packet must meet, declared in requirements.yaml | requirementId, document type, checks, appliesWhen, citations |
| ReviewRule | Deterministic Java check behind one requirement | ruleId, requirementId, evaluate(facts) → candidate findings |
| Finding | One detected issue | findingId, requirementId, ruleId, type, evidence, citations, status |
| Citation | The rule and regulation passage a finding rests on | ruleId, chunkId, section label |
| Action | An outbound step built from findings, such as a reminder email | actionId, action type, recipient role, draft, findingIds, status |
| TrajectoryEvent | One logged step of a session | sessionId, seq, timestamp, actor, eventType, payload, latency, tokens |

**Finding types:** MISSING, EXPIRED, UNSIGNED, INCONSISTENT, plus LATE for a record dated after its deadline (proposed, see D9).

**Finding status:** PROPOSED → VERIFIED or REJECTED. A finding still rejected after the revision cap becomes UNVERIFIED and goes to the human.

**Action status:** PROPOSED → PENDING_APPROVAL → APPROVED → EXECUTED, or REJECTED, or ESCALATED after timeouts.

**Evidence:** documentId + page + quoted text. A MISSING finding has no quote; its evidence is the packet's document list.

## 3. Functional requirements — core

The core takes a packet in and returns verified, cited findings plus an approval-gated action list, logging every step. Section 7 draws the session flow.

| ID | Requirement | Priority | Acceptance check |
| --- | --- | --- | --- |
| FR-01 | Accept a packet as a folder: manifest.json plus document files (PDF, TXT, MD) | Must | A malformed manifest is rejected before any LLM call |
| FR-02 | Pick the plugin from the manifest's pluginId; unknown IDs fail fast | Must | One build reviews daycare and onboarding packets with no code change |
| FR-03 | Use the manifest's asOfDate for all date logic, never the system clock | Must | Same packet on a different day gives the same rule results |
| FR-04 | Extract text per page from every document before review | Must | Page text is stored in the session and logged |
| FR-05 | Evaluate each requirement's appliesWhen against applicant attributes; check only applicable requirements | Must | A requirement whose condition is false yields no finding |
| FR-06 | Spawn one SessionActor per packet; it stops itself after returning the report | Must | No session actor remains after completion |
| FR-07 | Run sessions concurrently under a configurable limit | Should | Eval runs packets in parallel without passing the limit |
| FR-08 | Retrieve regulation passages and graph facts for the applicable requirements | Must | Each retrieval logs its query, chunk IDs and scores |
| FR-09 | Reviewer gets findings from Claude through tool use, as a structured report validated against a JSON schema | Must | Invalid output is retried once, then the step fails with an ERROR event |
| FR-10 | Every finding carries type, requirementId, at least one citation, and evidence | Must | Schema validation rejects a finding missing any of these |
| FR-11 | Standard checks (presence, signature, expiry, deadline, consistency) run in code from requirements.yaml, and plugin rules cover the rest. After field extraction the session runs every applicable rule, and the Reviewer gets their results; rules are not Reviewer tools | Must | Each rule has a unit test that needs no LLM |
| FR-12 | Before the Judge call, code checks that each quote appears on the cited page and each citation resolves | Must | A fabricated quote is rejected with no LLM call |
| FR-13 | Judge verifies each remaining finding in a separate Claude call (model configurable) and returns VERIFIED or REJECTED with a reason | Must | Every finding ends with exactly one final verdict event |
| FR-14 | Rejected findings go back to the Reviewer with the reason, at most 2 rounds | Must | After the cap the finding is UNVERIFIED and shown to the human, never dropped silently |
| FR-15 | Actions are built only from VERIFIED findings | Must | No action references an unverified finding |
| FR-16 | Each action type the plugin lists waits in ApprovalActor for approve or reject; unlisted types are denied | Must | No ACTION_EXECUTED event without an earlier APPROVED decision |
| FR-17 | A pending approval sends a reminder after a set delay and escalates after N reminders; a timeout never approves | Must | Timer test shows REMINDER, then ESCALATED, and no execution |
| FR-18 | Approved actions run through an ActionExecutor; v1 writes emails to a local outbox folder, never sends | Must | Approving a reminder creates one outbox file and one ACTION_EXECUTED event |
| FR-19 | The human can edit an action's draft before approving; the edit is logged | Could | The executed draft equals the last logged draft |
| FR-20 | Every LLM call, tool call, retrieval, verdict, approval step, action and error goes to TrajectoryLogger | Must | With a fake LLM, LLM_REQUEST events equal calls made |
| FR-21 | Trajectory is append-only JSONL per session; LLM events record model ID, tokens and latency | Must | seq strictly increases and replays the session in order |
| FR-22 | A completed session returns report.json (findings, actions, counts, trajectory path) and prints a Markdown summary | Must | report.json validates against its schema |
| FR-23 | A failed session still returns a partial report and its trajectory, with status FAILED | Must | A failing LLM client yields a FAILED report, not a hang |
| FR-24 | CLI commands: ingest, review (interactive approval) and eval (batch; records actions, never executes them) | Must | All three commands run in the demo |

## 4. Plugin contract

A domain is one plugin JAR implementing EnrollCheckPlugin. The core finds it with Java's ServiceLoader and never imports plugin code.

```java
public interface EnrollCheckPlugin {
    String id();                                 // matches manifest pluginId
    RequirementSet requirements();               // parsed from requirements.yaml
    List<ReviewRule> rules();                    // checks beyond the core's standard ones
    Corpus corpus();                             // regulation passages with section labels
    Set<ActionType> actionsRequiringApproval();  // each with a draft template
    default BusinessCalendar calendar() { return BusinessCalendar.usFederal(); }
}
```

| Plugin supplies | Form | Used for |
| --- | --- | --- |
| requirements.yaml | Resource file | Document types and their fields, requirements, checks, conditions, citations |
| Custom ReviewRules | Java classes | Logic the standard checks cannot express |
| Regulation corpus | Markdown or text, one section label per passage | Chunking, embedding, citations |
| Approval-gated actions | Action types + email templates | What needs sign-off and what the draft says |
| Business calendar | Optional override | Deadline math such as "3 business days" |
| Labeled test set | Packets + expected.json | Evaluation |

requirements.yaml uses one domain-free schema. Each document type lists the fields the Reviewer must extract; checks refer to those fields and to applicant attributes from the manifest.

```yaml
plugin: onboarding-ma
documentTypes:
  - id: form-i9
    label: Form I-9
    fields: [employeeName, dateOfBirth, section1Date, section2Date,
             employeeSignature, employerSignature]
requirements:
  - id: OB-02
    description: Form I-9 Section 2 completed by the third business day after start
    documentType: form-i9
    appliesWhen: always        # or e.g. { attribute: residency, equals: nonresident-alien }
    checks:
      - presence
      - signature: { field: employerSignature }
      - deadline: { field: section2Date, within: 3, unit: businessDays, after: startDate }
    citations: [ uscis-i9-instructions#section-2 ]
```

Contract rules:

- The core has no dependency on any plugin; plugins depend only on the core's spi package (Maven module graph plus an ArchUnit test).
- CI fails if core source contains a word from a domain deny-list (child, immunization, employee, I-9, EEC, and so on).
- Adding a plugin means adding its JAR to the classpath, with no core rebuild.
- Code both plugins need goes in the core; code only one needs stays in that plugin.

## 5. Domain plugins

Both plugins reach the same depth: requirements, rules, a cited corpus, a Neo4j graph, and 20–30 labeled packets each. Values marked "confirm" are taken from the corpus during the build, not from memory.

### daycare-ma — Massachusetts EEC childcare enrollment

| ID | Requirement | Checks | Finding types |
| --- | --- | --- | --- |
| DC-01 | Immunization record on file from a health care provider, with dates, or a valid exemption | presence, signature, custom (depth: D11) | MISSING, UNSIGNED, EXPIRED |
| DC-02 | Physician's exam form on file, signed, within its validity window (confirm) | presence, signature, expiry | MISSING, UNSIGNED, EXPIRED |
| DC-03 | Emergency contacts listed with name and phone, at least the minimum count (confirm) | presence, custom count | MISSING |
| DC-04 | Enrollment agreement signed by a parent or guardian | presence, signature | MISSING, UNSIGNED |
| DC-05 | Child's name and date of birth match across all documents | consistency | INCONSISTENT |

Expiry applies to every document type that declares a validity period. Corpus: Massachusetts EEC licensing regulations (606 CMR 7.00), one passage per regulation section.

### onboarding-ma — Massachusetts employee onboarding

| ID | Requirement | Checks | Finding types |
| --- | --- | --- | --- |
| OB-01 | Form I-9 Section 1 completed and signed by the employee by the first day of work | presence, signature, deadline | MISSING, UNSIGNED, LATE |
| OB-02 | Form I-9 Section 2 completed and signed by the employer by the third business day after start | presence, signature, deadline | MISSING, UNSIGNED, LATE |
| OB-03 | Federal Form W-4 on file and signed | presence, signature | MISSING, UNSIGNED |
| OB-04 | Massachusetts Form M-4 on file and signed; nonresident-alien variant per D12 | presence, signature, appliesWhen | MISSING, UNSIGNED |
| OB-05 | PFML notice given within 30 days of hire, with a signed acknowledgment or a record that the employee declined | presence, deadline, custom (signed or declined) | MISSING, UNSIGNED, LATE |
| OB-06 | New-hire report filed with DOR within 14 days of the first day of work | presence of a filing record, deadline | MISSING, LATE |
| OB-07 | Employee name and date of birth match across all forms | consistency | INCONSISTENT |

OB-01 is new: the proposal names only the Section 2 deadline, and USCIS also sets a day-one deadline for Section 1. Business-day counting (weekends, holidays) is confirmed from the I-9 instructions.

Corpus: USCIS Form I-9 instructions, IRS Form W-4 instructions, and Massachusetts DOR and DFML guidance on M-4, [new-hire reporting](https://www.mass.gov/how-to/report-new-hires) and the [PFML notice](https://www.mass.gov/info-details/informing-your-workforce-about-paid-family-and-medical-leave).

## 6. Knowledge layer: RAG and Neo4j

Neo4j 5.x holds both kinds of knowledge: regulation chunks with embeddings in a vector index, and a graph linking packets, documents, requirements, rules and regulation sections. Anthropic offers no embedding model of its own ([docs](https://platform.claude.com/docs/en/build-with-claude/embeddings)), so the embedding model is a separate choice (D5).

| ID | Requirement | Priority | Acceptance check |
| --- | --- | --- | --- |
| KR-01 | Chunk each corpus by regulation section (fallback: fixed size with overlap), with a stable chunkId and section label | Must | Re-ingesting the same corpus gives the same chunkIds |
| KR-02 | Embed chunks with a configurable embedding model and search them through a Neo4j vector index | Must | Top-k search returns chunkIds with scores |
| KR-03 | Filter retrieval by plugin, so one domain never sees another's regulations | Must | An onboarding query never returns a daycare chunk |
| KR-04 | Return each hit with its neighboring chunks (sentence-window retrieval) | Should | A hit arrives with its NEXT neighbors |
| KR-05 | Corpus ingestion runs only through the ingest command; a review never changes regulation nodes | Must | Regulation node count is unchanged after an eval run |
| KR-06 | At packet load, the core writes the Packet, its Documents, and SUBJECT_TO edges to applicable requirements | Must | The missing-documents query works on any loaded packet |
| KR-07 | The LLM reaches the graph only through named, parameterized queries; it never writes Cypher | Must | No tool accepts raw Cypher |

| Node | Key properties | Relationships out |
| --- | --- | --- |
| Plugin | id | DEFINES → Requirement |
| Packet | packetId, asOfDate | FOR → Applicant; CONTAINS → Document; SUBJECT_TO → Requirement |
| Applicant | applicantId, attributes | — |
| Document | documentId, pageCount | OF_TYPE → DocumentType |
| DocumentType | id, label, fields | — |
| Requirement | id, description, checks | REQUIRES → DocumentType; CHECKED_BY → Rule; CITES → RegulationChunk |
| Rule | ruleId | — |
| RegulationChunk | chunkId, section, text, embedding | NEXT → RegulationChunk |

Named queries the Reviewer can call: missingDocuments(packetId), requirementsFor(packetId), citationsFor(requirementId), searchRegulations(pluginId, text, k). The proposal's multi-hop example, "which documents are still missing and under which rule", becomes:

```cypher
MATCH (p:Packet {packetId: $packetId})-[:SUBJECT_TO]->(r:Requirement)-[:REQUIRES]->(t:DocumentType)
WHERE NOT EXISTS { (p)-[:CONTAINS]->(:Document)-[:OF_TYPE]->(t) }
OPTIONAL MATCH (r)-[:CITES]->(c:RegulationChunk)
RETURN r.id AS requirement, t.label AS documentType, collect(c.section) AS citations
```

## 7. Actor architecture

Seven actors run each review: the Supervisor spawns one SessionActor per packet, which asks three workers in turn and sends actions to the ApprovalActor.

```mermaid
flowchart TB
    CLI["CLI (staff reviewer)<br/>review · eval · ingest"]
    SUP["Supervisor<br/>one session per packet"]
    REG["Plugin registry<br/>ServiceLoader lookup"]
    APR["ApprovalActor<br/>timers: remind, escalate<br/>approved → outbox file"]
    SES["SessionActor<br/>per-session child, stops itself<br/>retrieve → review → judge → approve<br/>supervises its workers (backoff)"]
    TRJ["TrajectoryLogger<br/>every step, in order<br/>JSONL per session"]
    RET["Retriever<br/>vector search + named graph queries"]
    REV["Reviewer<br/>Claude tool loop → findings<br/>rules + retrieval as tools"]
    JDG["Judge<br/>code check, then Claude verdict<br/>≤ 2 revise rounds"]
    NEO[("Neo4j 5.x<br/>graph + vector index")]
    CLA["Claude API<br/>tool use · structured output · async calls"]

    CLI -->|packet| SUP
    REG -->|plugin| SUP
    SUP -->|spawn| SES
    SES -->|actions| APR
    APR -->|approval request| CLI
    CLI -->|approve / reject| APR
    SES -.->|tell| TRJ
    SES -->|ask| RET
    SES -->|ask| REV
    SES -->|ask| JDG
    JDG -->|rejected| REV
    RET --> NEO
    REV --> CLA
    JDG --> CLA

    classDef main stroke-width:3px
    classDef ext stroke-dasharray:4 3
    class SES main
    class NEO,CLA ext
```

*Solid arrows: ask or message (every ask has a timeout). Dotted: tell, fire-and-forget. Dashed boxes: external systems. External calls return a CompletionStage, piped back with pipeToSelf. Every actor tells TrajectoryLogger.*

Each course concept must be visible in code and covered by a test or the demo. The README maps each one to its class.

| Course concept | Where in EnrollCheck | Shown by |
| --- | --- | --- |
| Typed Behaviors, explicit protocols | Every actor; messages are Java records under one sealed interface per actor | No untyped receive anywhere |
| Behavior switching | SessionActor returns a new Behavior per phase | Unit test walks every phase with the fake LLM |
| Per-session child actor | One SessionActor per packet, stopped when its report is sent | No session actor left after completion |
| Ask from outside an actor | CLI submits a packet with AskPattern.ask and awaits the report | Demo |
| Request-response with ask | Session asks Retriever, Reviewer and Judge, each with a configurable timeout | A timeout becomes an ERROR event, not a hang |
| Adapted response | Approval decisions reach the session through a message adapter | Approval unit test |
| Generic response wrapper | Workers answer with StatusReply: a result or a validation error | Invalid-output test |
| Fire-and-forget | Every actor tells TrajectoryLogger | Trajectory complete, no replies awaited |
| pipeToSelf | Claude and Neo4j CompletionStages in Retriever, Reviewer and Judge | No blocking call in actor code |
| Timers | ApprovalActor reminders (fixed delay) and escalation (single timer) | Timer test with short delays |
| Supervision | Workers restart with backoff on client failure, then escalate | Fault-injection test |
| Cluster (D8) | Single-node cluster, Supervisor as cluster singleton, no sharding | Starts with cluster config |

## 8. Non-functional requirements

Safety and traceability come first: no unapproved action, no unsupported finding, and a complete trail for every session.

| ID | Area | Requirement | Acceptance check |
| --- | --- | --- | --- |
| NFR-01 | Safety | No outbound action runs without an APPROVED decision; timeouts and errors never approve | A check over every eval trajectory finds zero violations |
| NFR-02 | Grounding | A finding is VERIFIED only if its citation resolves and its quote is found on the cited page | The citation validator passes on every VERIFIED finding |
| NFR-03 | Traceability | Each finding links to the trajectory seq numbers of the LLM calls, tool calls and passages behind it | report.json lists seq numbers per finding |
| NFR-04 | Reliability | Claude and Neo4j calls retry with exponential backoff on 429, 5xx and timeouts (max 3 attempts), then the session fails cleanly | Fault-injection test with a failing fake client |
| NFR-05 | Non-blocking | No blocking I/O on Akka's default dispatcher: async clients with pipeToSelf, or a dedicated blocking dispatcher | Dispatcher declared in config; no blocking call in actor code |
| NFR-06 | Bounded cost | Per-session caps on LLM calls and tool steps (configurable); tokens logged per call | Hitting a cap ends the session with BUDGET_EXCEEDED |
| NFR-07 | Reproducibility | Pinned model ID and effort level (the model accepts no sampling parameters), model IDs pinned in config, asOfDate from the manifest, seeded test-set generator | Eval output records model IDs and a config hash |
| NFR-08 | Privacy | Synthetic data only; trajectories, reports and outbox are git-ignored; secrets come only from environment variables | CI fails on a committed .env file or key pattern |
| NFR-09 | Testability | CI runs with a scripted fake LLM and needs no API key; Neo4j tests use Testcontainers | GitHub Actions passes with no secrets set |
| NFR-10 | Portability | The core has no domain vocabulary and no plugin dependency | ArchUnit test and deny-list check pass in CI |
| NFR-11 | Performance | Review time per packet is measured per configuration; no hard target in v1 | Eval summary reports mean and max time |

## 9. Evaluation

The harness runs three configurations on both plugins' test sets and reports precision, recall, unsupported-claim rate and time per packet.

**Test sets**

- 20–30 synthetic packets per plugin, no real personal data (default 25, see D2).
- Built by a seeded generator: clean templates plus injected defects (drop a document, backdate a form, blank a signature, misspell a name), so labels are known by construction.
- At least 20% of packets are clean, to measure false positives.
- Each finding type appears in at least 3 packets per plugin; some packets carry several issues.
- Ground truth per packet in expected.json: a list of {requirementId, type, documentId?}, with a hand-checked sample.

| Config | Reviewer receives | Verification | Shows |
| --- | --- | --- | --- |
| 1 · LLM only | Packet text and the requirement list in the prompt; no tools | None | Baseline |
| 2 · LLM + RAG + graph | Tools: regulation search, graph queries, rule runner | None | What grounding adds |
| 3 · Full system | Same as config 2 | Code pre-check, Judge, revision loop | What verification adds |

**Metrics**

- Match: a reported finding matches an expected issue when requirementId and type agree, plus documentId when the label names one. Each expected issue matches at most once.
- Precision = matched findings ÷ reported findings. Recall = matched expected issues ÷ expected issues.
- A claim is supported when its citation resolves (ruleId in the plugin, chunkId in the corpus) and, unless MISSING, its quote appears on the cited page. Unsupported-claim rate = unsupported ÷ reported.
- Time = wall clock from session start to report, plus tokens per packet.
- Config 3 counts VERIFIED findings; UNVERIFIED ones are reported as a separate count.

Config 3's code pre-check pushes its structural unsupported rate near zero by design. To test real support, hand-check 30 random findings per configuration: does the cited passage actually back the finding?

Output: results.csv (one row per packet and configuration) and summary.md (one table per plugin, plus a per-type breakdown). One run per cell by default; --repeat 3 reports mean and range. Portability is logged in docs/core-changes.md, target zero entries.

## 10. Repository, build and deliverables

One GitHub repository, Maven multi-module, with CI that builds and tests every module without secrets. This spec lives in the repo as docs/SPEC.md.

| Module | Contains | Depends on |
| --- | --- | --- |
| enrollcheck-core | Actors, message protocols, spi package, standard checks, Claude, Neo4j and embedding clients, trajectory, report | — |
| plugin-daycare-ma | requirements.yaml, custom rules, EEC corpus, labeled test set | core spi |
| plugin-onboarding-ma | requirements.yaml, custom rules, federal and Massachusetts corpus, labeled test set | core spi |
| enrollcheck-app | CLI (ingest, review, eval), eval harness, test-set generator, config | core; plugins at runtime only |

**Build rules**

- Java 21 (records and sealed interfaces for message protocols), unless the course's Akka version needs 17.
- Akka Typed version pinned to the course setup; CI must resolve it without local-only credentials.
- Neo4j 5.x through docker-compose locally; Testcontainers in integration tests.
- Settings in application.conf; secrets only from environment variables (ANTHROPIC_API_KEY, NEO4J_URI, NEO4J_USER, NEO4J_PASSWORD, plus an embedding key if D5 needs one).
- GitHub Actions on every push and pull request: build, unit tests, integration tests.

| Deliverable | Contents | Done when |
| --- | --- | --- |
| Source on GitHub | The modules above, unit and integration tests, CI | CI is green on main |
| README | Architecture, setup, how to write a plugin, course concept → class map | A new reader runs the demo from the README alone |
| Final report | Design rationale, results for both plugins, core-change log, lessons learned | Its result tables come straight from summary.md |
| Live demo | Childcare packet → approval → audit trail → onboarding packet, no code change | The docs/demo.md script runs end to end |

## 11. Milestones and acceptance criteria

Four milestones, each ending in a demoable system. Dates wait on the final deadline (D1).

1. **M1 · Core skeleton.** Plugin SPI, message protocols, every actor, a stub Judge that verifies everything, a console approver, and a stub plugin with one rule.
    - Done when: review runs a stub packet end to end with the fake LLM and with one real Claude call, writes report.json and a trajectory, and CI is green.
2. **M2 · daycare-ma.** requirements.yaml, rules, EEC corpus ingested, Neo4j graph, real Claude Reviewer with tools, 20–30 labeled packets.
    - Done when: configs 1 and 2 run on the full daycare test set and summary.md is produced.
3. **M3 · Judge and approval.** Code pre-check, real JudgeActor with the revision loop, ApprovalActor with timers and escalation, outbox executor.
    - Done when: all three configs run on daycare-ma, the approval timer test passes, and no trajectory shows an unapproved execution.
4. **M4 · onboarding-ma.** Same depth as daycare-ma, added without core changes.
    - Done when: the three-way evaluation runs on both plugins, core-changes.md is empty or every entry is explained, and the demo script runs end to end.

If time runs short, cut in this order: draft editing (FR-19), repeated eval runs, sentence-window retrieval (KR-04), deeper immunization checks (D11).

## 12. Out of scope

v1 leaves out anything that touches real people, real systems or production operation.

- Real personal data, real packets from the centers, and real email or SMS sending.
- OCR of scanned or handwritten pages, and image documents (unless D3 changes).
- Checking the identity documents behind Form I-9 (Lists A, B, C) or E-Verify.
- Legal advice or a compliance guarantee; findings are review aids for staff.
- Authentication, multiple users, and a web UI (unless D6 changes).
- Cluster sharding, multi-node deployment and hosting.
- Akka Persistence: a crashed session restarts from scratch.
- Fine-tuning any model.

## 13. Open decisions

Twelve decisions shape the build. Each has a recommended default; once settled, it moves into the sections above.

| # | Decision | Options | Recommended default |
| --- | --- | --- | --- |
| D1 | Final deadline and milestone dates | — | Needed from you |
| D2 | Course expectations for evaluation format and test-set size | — | Ask the instructor; plan 25 packets per plugin meanwhile |
| D3 | Packet input format | (a) manifest + text-based PDF, TXT, MD, with text extracted locally (Apache PDFBox); (b) also send PDFs and images straight to Claude | (a): quotes can be checked in code |
| D4 | LLM client library | (a) the official [Anthropic Java SDK](https://platform.claude.com/docs/en/cli-sdks-libraries/sdks/java); (b) Spring AI, which the course LLM lecture names for use with Akka | (a): its async client returns CompletableFuture for pipeToSelf, and a hand-run tool loop logs every call. Switch to (b) if the course grades Spring AI use |
| D5 | Embedding model | (a) local in-process model (e.g. all-MiniLM-L6-v2 via ONNX); (b) Voyage AI API; (c) another hosted API | (a): free, offline, works in CI |
| D6 | Human interface | (a) CLI with interactive approval; (b) add a small HTTP API or web page | (a); (b) only as a stretch |
| D7 | Repository and starting point | (a) new multi-module repo, porting useful midterm pieces; (b) extend the midterm repo; (c) three separate repos | (a) |
| D8 | Cluster setup | (a) plain local ActorSystem; (b) like the midterm: single node, singleton supervisor, no sharding | (b) |
| D9 | Finding type for missed deadlines | Add LATE, or fold deadlines into EXPIRED | Add LATE |
| D10 | What config 1 includes | Pure LLM (no tools, no rules), or LLM plus rule results | Pure LLM baseline |
| D11 | daycare-ma values | Immunization depth (presence, provider signature, dates vs full dose-by-age schedule); exam validity window; minimum emergency contacts | Presence + signature + dates; you supply the window and the count |
| D12 | Nonresident-alien withholding form | The proposal says M-4A; confirm the current form name against DOR's forms before writing OB-04 | Verify before coding |

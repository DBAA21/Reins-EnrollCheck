# EnrollCheck — Requirements Specification (v0.2)

2026-12-02 · Weihong Lian

## Changes from v0.1

- Staff now work only in a web app; the CLI is for developers (D6 decided). New Section 4 covers screens, UI requirements, the REST API, design and usability.
- The code lives in the public Reins-EnrollCheck repo, now with plugin-api, plugin-testkit, BOM, web, CLI and plugin-stub modules (D7 decided).
- New Section 12: plugins stay extractable now and move to their own repos after course submission.
- requirements.yaml gains a display name and applicant form fields, so the upload form needs no code per domain.
- Approval decisions record who made them; packets and audit logs survive a restart.
- Five milestones instead of four: a thin web slice in M1, polish and a usability check in M5.
- New decisions D13–D15. Sections after 3 are renumbered.

Repo amendments to the v0.2 text (2026-12-02): NFR-07 keeps "pinned model ID and effort level" because `claude-opus-5-5` rejects sampling parameters; the spec lives at docs/SPEC.md; M4's portability check compares against the `m4-baseline` tag. Current decision status is in docs/DECISIONS.md.

Repo amendments (2026-12-02, design): the outbound email is called a document request, and "reminder" now means only the FR-17 approval reminder (glossary in section 2); FR-27–FR-30 added; D6 restated (the web app is a required deliverable); D14 settled on the notion base from awesome-design-md.

## 1. Purpose and scope

EnrollCheck reviews one enrollment packet against a domain's requirements and returns verified, cited findings. No outbound action runs without human approval.

It is a domain-free framework on Akka Typed (Java), with Claude as the reasoning engine and a web app for staff. All domain knowledge lives in plugins. Two plugins ship at equal depth: daycare-ma (Massachusetts EEC childcare enrollment) and onboarding-ma (Massachusetts employee onboarding).

| Role | Uses | What they do |
| --- | --- | --- |
| Staff reviewer | Web app | Uploads a packet, reads findings, approves or rejects proposed emails |
| Admin | Web app | Everything staff do, plus escalations, user accounts and corpus status |
| Plugin author | Code | Adds a domain by writing a plugin, with no core or UI change |
| Developer / evaluator | CLI | Ingests corpora and runs the evaluation harness |

The project succeeds when:

- A non-technical staff member uploads a packet, reads the findings and approves a document request in the web app without help.
- The three-configuration evaluation runs end to end on both plugins and reports all four metrics.
- onboarding-ma is added with zero core or UI changes, or every change is logged with a reason.
- The live demo, all in the browser, reviews a childcare packet, approves a document request, opens the audit log, then reviews an onboarding packet with no code change.
- No audit log contains an executed action without a prior approval.

## 2. Core concepts

The core and the web app speak only in generic terms. Words like child, employee or immunization appear only inside plugins.

| Term | Meaning | Key fields |
| --- | --- | --- |
| Packet | One applicant's documents plus a manifest | packetId, pluginId, applicant attributes, asOfDate, documents, status |
| Document | One file in a packet | documentId, declared type, file path, text per page |
| ApplicantField | One field of the upload form, declared by the plugin | id, label, type (text, date, choice, email), required |
| Requirement | A condition a packet must meet, declared in requirements.yaml | requirementId, document type, checks, appliesWhen, citations |
| ReviewRule | Deterministic Java check behind one requirement | ruleId, requirementId, evaluate(facts) → candidate findings |
| Finding | One detected issue | findingId, requirementId, ruleId, type, plain-language summary, evidence, citations, status |
| Citation | The rule and regulation passage a finding rests on | ruleId, chunkId, section label |
| Action | An outbound step built from findings, such as a document request (an email to the family or employee) | actionId, action type, recipient, draft, findingIds, status |
| ApprovalDecision | One person's decision on one action | actionId, decision, user, time, edited draft |
| TrajectoryEvent | One logged step of a session; the web app calls the trajectory the audit log | sessionId, seq, timestamp, actor, eventType, payload, latency, tokens |

**Packet status:** Uploaded → Reviewing → Needs approval → Done, or Failed.

**Finding types:** MISSING, EXPIRED, UNSIGNED, INCONSISTENT, plus LATE for a record dated after its deadline (proposed, see D9).

**Finding status:** PROPOSED → VERIFIED or REJECTED. A finding still rejected after the revision cap becomes UNVERIFIED and goes to the human.

**Action status:** PROPOSED → PENDING_APPROVAL → APPROVED → EXECUTED, or REJECTED, or ESCALATED after timeouts.

**Evidence:** documentId + page + quoted text. A MISSING finding has no quote; its evidence is the packet's document list.

**Glossary (words staff see; mirrored in DESIGN.md pattern h).**

| Term | Meaning |
| --- | --- |
| Document request | The email to a family or employee asking for missing or corrected documents; an Action |
| Approval reminder | The FR-17 nudge to the approver that a document request is still waiting. "Reminder" alone means only this |
| Escalated | No decision after the approval reminders, so an admin has to decide (FR-17). There is no separate "timed out" state |
| Saved to outbox | What happens to an approved document request in v1 (FR-18); nothing is sent |
| Issue | A finding, in staff-facing text |
| Second check | The Judge, in staff-facing text; "Double-checked" means VERIFIED |
| Needs review | A finding a person has to decide on (FR-27, FR-28) |
| Audit log | The trajectory, in staff-facing text |

## 3. Functional requirements — core

The core takes a packet in and returns verified, cited findings plus an approval-gated action list, logging every step. Section 8 draws the session flow.

| ID | Requirement | Priority | Acceptance check |
| --- | --- | --- | --- |
| FR-01 | Accept a packet from the web upload or the CLI; both produce a folder with manifest.json plus document files (PDF, TXT, MD) | Must | A malformed packet is rejected before any LLM call |
| FR-02 | Pick the plugin from the manifest's pluginId; unknown IDs fail fast | Must | One build reviews daycare and onboarding packets with no code change |
| FR-03 | Use the manifest's asOfDate for all date logic, never the system clock | Must | Same packet on a different day gives the same rule results |
| FR-04 | Extract text per page from every document before review | Must | Page text is stored in the session and logged |
| FR-05 | Evaluate each requirement's appliesWhen against applicant attributes; check only applicable requirements | Must | A requirement whose condition is false yields no finding |
| FR-06 | Spawn one SessionActor per packet; it stops itself after returning the report | Must | No session actor remains after completion |
| FR-07 | Run sessions concurrently under a configurable limit | Should | Eval runs packets in parallel without passing the limit |
| FR-08 | Retrieve regulation passages and graph facts for the applicable requirements | Must | Each retrieval logs its query, chunk IDs and scores |
| FR-09 | Reviewer gets findings from Claude through tool use, as a structured report validated against a JSON schema | Must | Invalid output is retried once, then the step fails with an ERROR event |
| FR-10 | Every finding carries type, requirementId, a plain-language summary, at least one citation, and evidence | Must | Schema validation rejects a finding missing any of these |
| FR-11 | Standard checks (presence, signature, expiry, deadline, consistency) run in code from requirements.yaml; plugin rules cover the rest; all are Reviewer tools | Must | Each rule has a unit test that needs no LLM |
| FR-12 | Before the Judge call, code checks that each quote appears on the cited page and each citation resolves | Must | A fabricated quote is rejected with no LLM call |
| FR-13 | Judge verifies each remaining finding in a separate Claude call (model configurable) and returns VERIFIED or REJECTED with a reason | Must | Every finding ends with exactly one final verdict event |
| FR-14 | Rejected findings go back to the Reviewer with the reason, at most 2 rounds | Must | After the cap the finding is UNVERIFIED and shown to the human, never dropped silently |
| FR-15 | Actions are built only from VERIFIED findings | Must | No action references an unverified finding |
| FR-16 | Each action type the plugin lists waits in ApprovalActor for a decision from a named user; unlisted types are denied | Must | No ACTION_EXECUTED event without an earlier APPROVED decision naming its user |
| FR-17 | A pending approval sends an approval reminder to the approver after a set delay and escalates after N approval reminders; a timeout never approves | Must | Timer test shows REMINDER, then ESCALATED, and no execution |
| FR-18 | Approved actions run through an ActionExecutor; v1 writes emails to a local outbox folder, never sends | Must | Approving a document request creates one outbox file and one ACTION_EXECUTED event |
| FR-19 | The human can edit an action's draft before approving; the edit is logged | Should | The executed draft equals the last logged draft |
| FR-20 | Every LLM call, tool call, retrieval, verdict, approval step, action and error goes to TrajectoryLogger | Must | With a fake LLM, LLM_REQUEST events equal calls made |
| FR-21 | Trajectory is append-only JSONL per session; LLM events record model ID, tokens and latency | Must | seq strictly increases and replays the session in order |
| FR-22 | A completed session returns report.json (findings, actions, counts, trajectory path) and prints a Markdown summary | Must | report.json validates against its schema |
| FR-23 | A failed session still returns a partial report and its trajectory, with status FAILED | Must | A failing LLM client yields a FAILED report, not a hang |
| FR-24 | CLI for developers: ingest, review (scripted) and eval (batch; records actions, never executes them) | Must | All three commands run from a fresh clone |
| FR-25 | Packets, reports and audit logs are stored on disk and survive a restart; a session cut off by a restart shows as Failed with a retry option | Must | Restart mid-review: list intact, packet Failed, retry works |
| FR-26 | A review can be re-run; each run keeps its own report and audit log | Should | Two runs of one packet appear as two entries |
| FR-27 | A finding the Judge still rejects after FR-14's revision cap (2 rounds) becomes UNVERIFIED and is shown to staff as Needs review, in the "Needs a human look" group (UI-06) | Must | With a fake Judge that always rejects, the finding ends UNVERIFIED after 2 rounds and the web app shows it as Needs review |
| FR-28 | A finding without a valid citation (its ruleId is not in the plugin or its chunkId is not in the corpus) is shown and marked unsupported. It never goes into an outbound email, since FR-15 allows only VERIFIED findings (D16). A person can mark it reviewed, which clears the unsupported flag; the mark is logged | Must | A finding with an unresolvable citation appears marked unsupported, no action references it, and a review mark clears the flag and is logged (D16) |
| FR-29 | A revealed SSN, date of birth or health detail is masked again after 60 seconds or when the user leaves the view | Should | Browser test: a revealed value is masked again at 60 s and after navigating away |
| FR-30 | Each reveal of a masked value is recorded in the audit log | Could | One reveal adds one event naming the user and the field |

## 4. Web app for staff

Staff use EnrollCheck only through a web app in the browser; they never see the command line, JSON or YAML. An operator starts the system with one command, and staff open a link.

| Screen | What staff do there | Priority |
| --- | --- | --- |
| Packets (home) | See every packet with its status, domain, applicant and issue count; search and filter | Must |
| New packet | Pick the domain, fill a short applicant form, drag in documents, start the review | Must |
| Packet review | Watch progress live, then read findings as plain-language cards with evidence and the rule behind each | Must |
| Approvals | One queue of emails waiting for sign-off across all packets; read the draft, then approve, reject or edit | Must |
| Audit log | A readable timeline of every step and decision for one packet; download the raw log | Must |
| Outbox | Approved emails, labeled "simulated — not sent" | Should |
| Document viewer | Open a document at the cited page, with the quoted text highlighted | Should |
| Admin | Installed domains, corpus ingest status, user accounts | Could |

| ID | Requirement | Priority | Acceptance check |
| --- | --- | --- | --- |
| UI-01 | The applicant form is built from the plugin's applicantFields, and the web app writes manifest.json itself | Must | A new plugin's form appears with no frontend change |
| UI-02 | Upload takes drag-and-drop of PDF, TXT and MD files or one zip, and checks type and size before accepting | Must | A .docx or oversized file is refused with a plain message |
| UI-03 | Staff may tag each document's type from the plugin's list, or leave it for the Reviewer to classify | Should | An untagged packet still reviews |
| UI-04 | Review progress updates live without a page refresh: current phase and elapsed time | Must | The phase on screen changes within 2 s of the session |
| UI-05 | Each finding card shows a type badge, one plain-language sentence, the requirement, the cited regulation excerpt, and the evidence quote with document and page | Must | All parts present on every VERIFIED finding |
| UI-06 | UNVERIFIED findings sit in their own "Needs a human look" group | Must | Never mixed with verified findings |
| UI-07 | Staff can dismiss a finding as wrong, with a reason; the dismissal is logged | Should | The dismissal appears in the audit log |
| UI-08 | Approve, reject or edit a draft in one step; each decision records who made it and when | Must (edit: Should) | The audit log names the user behind every decision |
| UI-09 | Waiting approvals show their age; approval reminders and escalations appear as badges and a banner | Must | Timer test shows the approval-reminder badge, then the escalated state |
| UI-10 | The audit log uses plain event names (for example "Judge rejected finding 3: quote not found"), with filters and a raw-JSON toggle | Must | Every trajectory event has a readable line |
| UI-11 | The frontend holds no domain words; every domain label (fields, document types, requirement names) comes from the plugin through the API | Must | The frontend passes the same deny-list check as the core |
| UI-12 | Errors are plain and actionable, with a retry button (for example "The review stopped because Claude did not respond. Try again.") | Must | A fault-injection run shows the message and retry works |
| UI-13 | Sign-in with simple local accounts and two roles, Staff and Admin (D15) | Should | Signed-out users see only the sign-in page |

**Design and usability**

- One DESIGN.md at the repo root sets the visual language: a file picked from [VoltAgent/awesome-design-md](https://github.com/VoltAgent/awesome-design-md) (MIT), adapted with EnrollCheck's own name and colors, with its source noted (D14: the notion file).
- Its tokens (colors, type, spacing) go into the Tailwind theme in M1, so screens never need restyling later.
- Plain words everywhere: "Audit log", not "trajectory"; "Needs approval", not "PENDING_APPROVAL".
- Works on laptops and tablets in current Chrome, Edge and Safari; WCAG 2.1 AA contrast; keyboard access for the core tasks.
- English interface, with all strings in one translation file so a Chinese version can follow (Could).
- Usability check (Should): two non-technical staff upload a packet, read the findings and approve a document request unaided; what they stumble on goes into the final report.

**REST API** (domain-free; the frontend and the tests use only these)

| Method and path | Purpose |
| --- | --- |
| GET /api/plugins | Installed domains with display names, applicant fields and document types |
| POST /api/packets | Upload documents plus the applicant form; starts a review |
| GET /api/packets | Packet list with status and issue counts |
| GET /api/packets/{id} | Report: findings, actions, status |
| GET /api/packets/{id}/events | Live progress (server-sent events) |
| GET /api/packets/{id}/audit | Audit log, paged; raw JSONL download |
| GET /api/packets/{id}/documents/{docId} | Document file for the viewer |
| POST /api/packets/{id}/rerun | Start a new review of the same packet |
| POST /api/packets/{id}/findings/{findingId}/dismiss | Dismiss a finding with a reason |
| GET /api/approvals | Waiting actions across all packets |
| POST /api/approvals/{actionId} | Approve, reject or edit; the server records the signed-in user |
| GET /api/outbox | Executed (simulated) emails |

## 5. Plugin contract

A domain is one plugin JAR implementing EnrollCheckPlugin from the thin enrollcheck-plugin-api module. The core finds plugins with Java's ServiceLoader and never imports plugin code.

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
| requirements.yaml | Resource file | Display name, applicant form fields, document types and their fields, requirements, checks, conditions, citations |
| Custom ReviewRules | Java classes | Logic the standard checks cannot express |
| Regulation corpus | Markdown or text, one section label per passage | Chunking, embedding, citations |
| Approval-gated actions | Action types + email templates | What needs sign-off and what the draft says |
| Business calendar | Optional override | Deadline math such as "3 business days" |
| Neo4j seed data | Optional Cypher | Graph structure beyond what the core derives from requirements.yaml |
| Labeled test set | Packets + expected.json | Evaluation |

requirements.yaml uses one domain-free schema. The web app builds its upload form from applicantFields; each document type lists the fields the Reviewer must extract; checks refer to those fields and to applicant attributes. An excerpt:

```yaml
plugin: onboarding-ma
displayName: Employee onboarding (Massachusetts)
applicantFields:
  - { id: employeeName, label: Employee name, type: text, required: true }
  - { id: startDate, label: First day of work, type: date, required: true }
  - { id: residency, label: Tax residency, type: choice, options: [resident, nonresident-alien] }
  - { id: email, label: Employee email, type: email, required: true }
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

- Plugins depend only on enrollcheck-plugin-api, plus enrollcheck-plugin-testkit in test scope; never on core internals (ArchUnit test).
- CI fails if the core or the frontend contains a word from a domain deny-list (child, immunization, employee, I-9, EEC, and so on).
- Adding a plugin means adding its JAR, with no core, web or frontend rebuild.
- Code both plugins need goes in the core; code only one needs stays in that plugin.

## 6. Domain plugins

Both plugins reach the same depth: requirements, rules, a cited corpus, a Neo4j graph, and 20–30 labeled packets each. Values marked "confirm" are taken from the corpus during the build, not from memory.

### daycare-ma — Massachusetts EEC childcare enrollment

| ID | Requirement | Checks | Finding types |
| --- | --- | --- | --- |
| DC-01 | Immunization record on file from a health care provider, with dates, or a valid exemption | presence, signature, custom (depth: D11) | MISSING, UNSIGNED, EXPIRED |
| DC-02 | Physician's exam form on file, signed, within its validity window (confirm) | presence, signature, expiry | MISSING, UNSIGNED, EXPIRED |
| DC-03 | Emergency contacts listed with name and phone, at least the minimum count (confirm) | presence, custom count | MISSING |
| DC-04 | Enrollment agreement signed by a parent or guardian | presence, signature | MISSING, UNSIGNED |
| DC-05 | Child's name and date of birth match across all documents | consistency | INCONSISTENT |

Applicant form: child name, date of birth, enrollment start date, parent or guardian name and email. Expiry applies to every document type that declares a validity period. Corpus: Massachusetts EEC licensing regulations (606 CMR 7.00), one passage per regulation section.

### onboarding-ma — Massachusetts employee onboarding

| ID | Requirement | Checks | Finding types |
| --- | --- | --- | --- |
| OB-01 | Form I-9 Section 1 completed and signed by the employee by the first day of work | presence, signature, deadline | MISSING, UNSIGNED, LATE |
| OB-02 | Form I-9 Section 2 completed and signed by the employer by the third business day after start | presence, signature, deadline | MISSING, UNSIGNED, LATE |
| OB-03 | Federal Form W-4 on file and signed | presence, signature | MISSING, UNSIGNED |
| OB-04 | Massachusetts Form M-4 on file and signed, for every employee (D12: there is no M-4A) | presence, signature | MISSING, UNSIGNED |
| OB-05 | PFML notice given within 30 days of hire, with a signed acknowledgment or a record that the employee declined | presence, deadline, custom (signed or declined) | MISSING, UNSIGNED, LATE |
| OB-06 | New-hire report filed with DOR within 14 days of the first day of work | presence of a filing record, deadline | MISSING, LATE |
| OB-07 | Employee name and date of birth match across all forms | consistency | INCONSISTENT |

Applicant form: employee name, date of birth, first day of work, tax residency, employee email. OB-01 is new in this spec: the proposal names only the Section 2 deadline, and USCIS also sets a day-one deadline for Section 1. Business-day counting (weekends, holidays) is confirmed from the I-9 instructions.

Corpus: USCIS Form I-9 instructions, IRS Form W-4 instructions, and Massachusetts DOR and DFML guidance on M-4, [new-hire reporting](https://www.mass.gov/how-to/report-new-hires) and the [PFML notice](https://www.mass.gov/info-details/informing-your-workforce-about-paid-family-and-medical-leave).

## 7. Knowledge layer: RAG and Neo4j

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

## 8. Architecture

Seven actors run each review behind a thin web layer: the Supervisor spawns one SessionActor per packet, which asks three workers in turn and sends actions to the ApprovalActor.

```mermaid
flowchart TB
    UI["Web app (staff)<br/>upload · findings · approvals · audit log"]
    WEB["Web layer<br/>REST API + live updates"]
    CLI["CLI (developer)<br/>ingest · eval"]
    REG["Plugin registry<br/>ServiceLoader lookup"]
    SUP["Supervisor<br/>one session per packet"]
    APR["ApprovalActor<br/>timers: remind, escalate<br/>approved → outbox"]
    SES["SessionActor<br/>per-session child, stops itself<br/>retrieve → review → judge → approve<br/>supervises its workers (backoff)"]
    TRJ["TrajectoryLogger<br/>every step, JSONL per session"]
    RET["Retriever<br/>vector search + named graph queries"]
    REV["Reviewer<br/>Claude tool loop → findings<br/>rules + retrieval as tools"]
    JDG["Judge<br/>code check, then Claude verdict<br/>≤ 2 revise rounds"]
    NEO[("Neo4j 5.x<br/>graph + vector index")]
    CLA["Claude API<br/>tool use · structured output · async calls"]

    UI -->|HTTP| WEB
    WEB -.->|live updates| UI
    WEB -->|submit, status| SUP
    CLI -->|submit, eval| SUP
    REG -->|plugin| SUP
    SUP -->|spawn| SES
    SES -->|actions| APR
    WEB -->|approve / reject| APR
    SES -.->|tell| TRJ
    WEB -->|reads audit log| TRJ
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

*Solid arrows: ask or message (every ask has a timeout). Dotted: tell or live update. Dashed boxes: external systems. External calls return a CompletionStage, piped back with pipeToSelf. Every actor tells TrajectoryLogger.*

Each course concept must be visible in code and covered by a test or the demo. The README maps each one to its class.

| Course concept | Where in EnrollCheck | Shown by |
| --- | --- | --- |
| Typed Behaviors, explicit protocols | Every actor; messages are Java records under one sealed interface per actor | No untyped receive anywhere |
| Behavior switching | SessionActor returns a new Behavior per phase | Unit test walks every phase with the fake LLM |
| Per-session child actor | One SessionActor per packet, stopped when its report is sent | No session actor left after completion |
| Ask from outside an actor | The web layer and CLI submit packets and read status with AskPattern.ask | API test and demo |
| Request-response with ask | Session asks Retriever, Reviewer and Judge, each with a configurable timeout | A timeout becomes an ERROR event, not a hang |
| Adapted response | Approval decisions reach the session through a message adapter | Approval unit test |
| Generic response wrapper | Workers answer with StatusReply: a result or a validation error | Invalid-output test |
| Fire-and-forget | Every actor tells TrajectoryLogger | Trajectory complete, no replies awaited |
| pipeToSelf | Claude and Neo4j CompletionStages in Retriever, Reviewer and Judge | No blocking call in actor code |
| Timers | ApprovalActor reminders (fixed delay) and escalation (single timer) | Timer test with short delays |
| Supervision | Workers restart with backoff on client failure, then escalate | Fault-injection test |
| Cluster (D8) | Single-node cluster, Supervisor as cluster singleton, no sharding | Starts with cluster config |

## 9. Non-functional requirements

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
| NFR-08 | Privacy | Synthetic data only; uploads, trajectories, reports and outbox live in a git-ignored data folder; secrets come only from environment variables | CI fails on a committed .env file or key pattern |
| NFR-09 | Testability | CI runs with a scripted fake LLM and needs no API key; Neo4j tests use Testcontainers; frontend unit tests plus one browser test of the staff flow | GitHub Actions passes with no secrets set |
| NFR-10 | Portability | The core and frontend hold no domain vocabulary; the core has no plugin dependency | ArchUnit test and deny-list check pass in CI |
| NFR-11 | Performance | Review time per packet is measured per configuration; no hard target in v1 | Eval summary reports mean and max time |
| NFR-12 | Usability | The core staff tasks need no training | Usability check in Section 4 |
| NFR-13 | Web security | Listens on localhost by default; uploads checked by type and size; sign-in required when enabled; no secret ever reaches the browser | Disallowed upload refused; the API key appears in no response |
| NFR-14 | Startup | One command (docker compose up) starts Neo4j and the app; staff only open a link | README quick start works on a clean machine with Docker |

## 10. Evaluation

The harness runs three configurations on both plugins' test sets and reports precision, recall, unsupported-claim rate and time per packet. The usability check (Section 4) is reported separately.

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

## 11. Repository, build and deliverables

One public GitHub repository, Reins-EnrollCheck, Maven multi-module, with CI that builds and tests everything without secrets. This spec lives in the repo as docs/SPEC.md.

| Module | Contains | Depends on |
| --- | --- | --- |
| enrollcheck-bom | Versions of all modules and key libraries | — |
| enrollcheck-plugin-api | EnrollCheckPlugin, ReviewRule and data types only; semantic versioning | — |
| enrollcheck-plugin-testkit | Fake LLM, plugin loader, run-one-packet harness | plugin-api |
| enrollcheck-core | Actors, protocols, standard checks, Claude, Neo4j and embedding clients, trajectory, report | plugin-api |
| enrollcheck-web | REST API, live updates, sign-in; serves the built frontend | core |
| frontend/ | React + TypeScript + Vite + Tailwind source, built into enrollcheck-web | — |
| enrollcheck-cli | ingest, scripted review, eval harness, test-set generator | core |
| plugin-stub | One-rule plugin for core and web tests | plugin-api |
| plugin-daycare-ma | requirements.yaml, rules, EEC corpus, Neo4j seed data, labeled test set | plugin-api; testkit (test) |
| plugin-onboarding-ma | Same for onboarding | plugin-api; testkit (test) |

**Build rules**

- Java 21 (records and sealed interfaces for message protocols), unless the course's Akka version needs 17.
- Akka Typed version pinned to the course setup; CI must resolve it without local-only credentials.
- Maven builds the frontend too, so one mvn package produces the whole app; CI installs a Node LTS release.
- Neo4j 5.x and the app run through docker compose; integration tests use Testcontainers.
- Secrets only from environment variables: ANTHROPIC_API_KEY, NEO4J_URI, NEO4J_USER, NEO4J_PASSWORD, plus an embedding key if D5 needs one.
- The existing CI stays (build workflow, Dependabot, CodeQL, branch ruleset); add frontend lint, unit tests and the browser test of the staff flow.

| Deliverable | Contents | Done when |
| --- | --- | --- |
| Source on GitHub | The modules above, unit, integration and browser tests, CI | CI is green on main |
| README | Architecture, one-command quick start, how to write a plugin, course concept → class map | A new reader runs the demo from the README alone |
| Staff guide | One page with screenshots: upload, read findings, approve, open the audit log | A staff member follows it without help |
| Final report | Design rationale, results for both plugins, usability notes, core-change log, lessons learned | Its result tables come straight from summary.md |
| Live demo | In the browser: childcare packet → findings → approval → audit log → onboarding packet, no code change | The docs/demo.md script runs end to end |

## 12. Plugin extraction readiness

Both plugins stay in this repo until the course is submitted, then move to their own repos. Until then they are written so the move is mechanical, with no refactoring.

| ID | Rule now | Priority | Check |
| --- | --- | --- | --- |
| PX-01 | Plugins depend only on enrollcheck-plugin-api, plus enrollcheck-plugin-testkit in test scope; never on core internals | Must | ArchUnit test |
| PX-02 | All plugin assets (requirements.yaml, rules, regulation corpus, Neo4j seed data, labeled test set) live inside the plugin module; no references to sibling modules or repo-root files | Must | Each plugin builds and tests with only api, testkit and the BOM |
| PX-03 | Plugin poms take versions from enrollcheck-bom, not from private parent-pom settings | Must | A plugin pom builds when copied out with only the BOM |
| PX-04 | enrollcheck-plugin-api follows semantic versioning; every breaking interface change gets a major version and an entry in docs/decisions | Must | Version bump and decision entry on every breaking api change |
| PX-05 | The web app and CLI can also load plugin JARs from a plugins/ folder | Could | Dropping the stub JAR into plugins/ adds its domain to the upload screen |

This rule is in CLAUDE.md so the coding agent follows it from the start (see "Plugin extraction readiness (decision)" there).

Extraction steps, after course submission:

1. Publish enrollcheck-plugin-api, enrollcheck-plugin-testkit and enrollcheck-bom to Maven Central under io.github.dbaa21, or through JitPack. Avoid GitHub Packages here: its Maven registry needs a token even for public packages, which blocks outside users.
2. Extract each plugin with its history: git filter-repo --subdirectory-filter plugin-daycare-ma, then the same for plugin-onboarding-ma.
3. Keep plugin-stub in the main repo for tests; the app loads plugins from the plugins/ folder or as Maven dependencies.
4. Give each plugin repo a slim CI (build, CodeQL, Dependabot) generated from a template repository.
5. Optional: an enrollcheck-plugin-template repo showing a third-party plugin built elsewhere and dropped in as a JAR.

## 13. Milestones and acceptance criteria

Five milestones, each ending in a demoable system. Dates wait on the final deadline (D1).

1. **M1 · Skeleton end to end.** BOM, plugin-api, testkit, core actors with a stub Judge and an auto-approver, fake LLM, plugin-stub, REST API, and a bare web page that uploads a stub packet and shows its report; DESIGN.md tokens wired into the Tailwind theme.
    - Done when: a stub packet goes from browser upload to report, and also through the CLI, with one real Claude call; CI is green.
2. **M2 · daycare-ma.** requirements.yaml with applicant fields, rules, EEC corpus ingested, Neo4j graph, real Claude Reviewer with tools, 20–30 labeled packets; New packet and Packet review screens.
    - Done when: a daycare packet is uploaded through the form and its findings read in the browser; configs 1 and 2 run on the daycare test set.
3. **M3 · Judge, approvals and audit.** Code pre-check, real Judge with the revision loop, ApprovalActor with timers and escalation, outbox; Approvals, Audit log and Outbox screens; sign-in.
    - Done when: all three configs run on daycare-ma, the timer test passes, and every approval in the audit log names its user.
4. **M4 · onboarding-ma.** Same depth as daycare-ma, added with no core or UI change.
    - Done when: the onboarding form and findings appear in the web app without frontend edits, and the three-way evaluation runs on both plugins. Portability: `git diff --stat m4-baseline..HEAD -- enrollcheck-core enrollcheck-web frontend` is empty, or every change is listed in docs/core-changes.md with its reason.
5. **M5 · Polish and usability.** Document viewer, visual polish against DESIGN.md, staff guide, usability check with two staff, demo script.
    - Done when: two staff complete the core tasks unaided and the browser demo runs end to end.

If time runs short, cut in this order: quote highlighting, draft editing (FR-19), the Admin screen, repeated eval runs, sentence-window retrieval (KR-04), deeper immunization checks (D11).

## 14. Out of scope

v1 leaves out anything that touches real people, real systems or public hosting.

- Real personal data, real packets from the centers, and real email or SMS sending.
- Public hosting, cloud deployment, single sign-on and multi-tenant use; the app runs on one machine.
- Phone-sized layouts; the web app targets laptops and tablets.
- OCR of scanned or handwritten pages, and image documents (unless D3 changes).
- Checking the identity documents behind Form I-9 (Lists A, B, C) or E-Verify.
- Legal advice or a compliance guarantee; findings are review aids for staff.
- Cluster sharding and multi-node deployment.
- Akka Persistence for in-flight sessions: a session cut off by a restart is marked Failed and re-run.
- Fine-tuning any model.
- The plugin extraction itself (Section 12), which happens after course submission.

## 15. Open decisions

Sixteen decisions shape the build; D6, D7, D12 and D14 are now settled. Each open one has a recommended default; once settled, it moves into the sections above. The current status of every decision is tracked in docs/DECISIONS.md.

| # | Decision | Options | Recommended default |
| --- | --- | --- | --- |
| D1 | Final deadline and milestone dates | — | Needed from you |
| D2 | Course expectations for evaluation format and test-set size | — | Ask the instructor; plan 25 packets per plugin meanwhile |
| D3 | Packet input format | (a) manifest + text-based PDF, TXT, MD, with text extracted locally (Apache PDFBox); (b) also send PDFs and images straight to Claude | (a): quotes can be checked in code |
| D4 | LLM client library | (a) the official [Anthropic Java SDK](https://platform.claude.com/docs/en/cli-sdks-libraries/sdks/java); (b) Spring AI, which the course LLM lecture names for use with Akka | (a): its async client returns CompletableFuture for pipeToSelf, and a hand-run tool loop logs every call. Switch to (b) if the course grades Spring AI use; D13 (a) makes that easy |
| D5 | Embedding model | (a) local in-process model (e.g. all-MiniLM-L6-v2 via ONNX); (b) Voyage AI API; (c) another hosted API | (a): free, offline, works in CI |
| D6 | Human interface | — | **Decided:** staff use the web app (Section 4), a required deliverable; the CLI is for development and evaluation only |
| D7 | Repository | — | **Decided:** one public repo, Reins-EnrollCheck; plugins move out after submission (Section 12) |
| D8 | Cluster setup | (a) plain local ActorSystem; (b) like the midterm: single node, singleton supervisor, no sharding | (b) |
| D9 | Finding type for missed deadlines | Add LATE, or fold deadlines into EXPIRED | Add LATE |
| D10 | What config 1 includes | Pure LLM (no tools, no rules), or LLM plus rule results | Pure LLM baseline |
| D11 | daycare-ma values | Immunization depth (presence, provider signature, dates vs full dose-by-age schedule); exam validity window; minimum emergency contacts | Presence + signature + dates; you supply the window and the count |
| D12 | Nonresident-alien withholding form | — | **Decided:** DOR has no Form M-4A; nonresident aliens file the regular Form M-4, so OB-04 has no variant |
| D13 | Web stack | (a) Spring Boot web layer (REST, uploads, server-sent events) hosting the ActorSystem, with React, TypeScript, Vite and Tailwind; (b) Akka HTTP with the same frontend; (c) server-rendered pages | (a): a stack the author already knows, with uploads and live updates built in, and it keeps Spring AI open |
| D14 | Design guidance | — | **Decided:** the notion file from awesome-design-md, adapted as DESIGN.md (warm, calm, easy to read); the earlier IBM base is retired |
| D16 | Unsupported findings and FR-15 | (a) a finding marked reviewed (FR-28) may go into a document request, as an exception to FR-15; (b) FR-15 holds: only VERIFIED findings go into document requests, and marking reviewed only clears the unsupported flag | **Decided:** (b), FR-15 holds (owner, 2026-12-02) |
| D15 | Sign-in | (a) no accounts: staff type their name when deciding; (b) simple local accounts with Staff and Admin roles | (b) as a Should; (a) is acceptable for the demo |

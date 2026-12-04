# EnrollCheck — Requirements Specification (v0.3)

2026-12-02 · Weihong Lian

## Changes from v0.2

- EnrollCheck is now multi-tenant general software: each customer organization signs in and works only with its own data (new Section 4).
- Three roles: Platform admin, Org admin and Staff. Sign-in is a Must (D15 decided).
- Plugin isolation is spelled out: a plugin sees only its own rules and knowledge, and an organization uses only the plugins it enabled.
- The knowledge base has two layers: shared regulations per plugin, and each organization's private knowledge (Section 8). Organizations may add or tighten requirements, never loosen them (D16).
- New Section 10: PostgreSQL holds application data, Neo4j holds knowledge, and a per-organization folder holds uploaded files (D17 decided).
- New module enrollcheck-store for database access and migrations. The audit log moves into an append-only table, with JSONL export.
- New admin screens. The demo uses two organizations to show isolation.
- Sign-in, the organization model and the database land in M1. Sections after 3 are renumbered.

Amendments to v0.3 (owner, 2026-12-03): no pinned model, with a platform default model and optional per-organization model connections (new subsection "Model connections" in Section 4, D18, NFR-07 rewritten); D12 closed, so OB-04 has no variant and onboarding-ma has no tax-residency field; uploaded files behind a FileStore interface (DS-07); deployment readiness rules (new Section 13, DR-01 to DR-18, D19; later sections renumbered).

## 1. Purpose and scope

EnrollCheck is general software: an organization signs in, enables the domains it needs, and reviews its own packets against those domains' requirements. Every finding is verified and cited, and no outbound action runs without human approval.

It is a domain-free, multi-tenant framework on Akka Typed (Java), with Claude as the reasoning engine and a web app for staff. All domain knowledge lives in plugins; each organization's data and private knowledge stay inside that organization. Two plugins ship at equal depth: daycare-ma (Massachusetts EEC childcare enrollment) and onboarding-ma (Massachusetts employee onboarding).

| Role | Uses | What they do |
| --- | --- | --- |
| Platform admin | Web app, CLI | Creates organizations and their first admin, installs plugins, ingests shared regulations |
| Org admin | Web app | Manages the organization's users, enabled domains, private knowledge and settings; handles escalations; can do everything staff do |
| Staff | Web app | Uploads packets, reads findings, approves or rejects proposed emails |
| Plugin author | Code | Adds a domain by writing a plugin, with no core or UI change |
| Developer / evaluator | CLI | Runs the evaluation harness |

The project succeeds when:

- A non-technical staff member signs in, uploads a packet, reads the findings and approves a reminder without help.
- A user of one organization can never see another organization's packets, findings, audit logs or private knowledge, proven by automated tests and shown in the demo.
- The three-configuration evaluation runs end to end on both plugins and reports all four metrics.
- onboarding-ma is added with zero core or UI changes, or every change is logged with a reason.
- The live demo, all in the browser, uses two organizations: a childcare center with both plugins and a company with onboarding only. Each reviews a packet and approves a reminder, and neither can see the other's data.
- No audit log contains an executed action without a prior approval.

## 2. Core concepts

The core and the web app speak only in generic terms. Words like child, employee or immunization appear only inside plugins.

| Term | Meaning | Key fields |
| --- | --- | --- |
| Organization | One customer; the unit of data isolation | orgId, name, enabled plugins, settings (email sender name, escalation contact) |
| User | A person who signs in; belongs to exactly one organization (platform admins belong to none) | userId, orgId, name, email, role, password hash, active |
| Packet | One applicant's documents plus a manifest, inside one organization | packetId, orgId, pluginId, applicant attributes, asOfDate, documents, status |
| Document | One file in a packet | documentId, declared type, storage path, text per page |
| ApplicantField | One field of the upload form, declared by the plugin | id, label, type (text, date, choice, email), required |
| Requirement | A condition a packet must meet, declared in requirements.yaml | requirementId, document type, checks, appliesWhen, citations |
| OrgRequirement | A requirement an organization adds, or a value it tightens, on top of a plugin | orgId, pluginId, added requirement or override, citation to an org policy |
| ReviewRule | Deterministic Java check behind one requirement | ruleId, requirementId, evaluate(facts) → candidate findings |
| KnowledgeChunk | One retrievable passage | chunkId, pluginId, scope (shared or org), orgId (org scope only), source type (regulation or org policy), section, text, embedding |
| Finding | One detected issue | findingId, requirementId, ruleId, type, plain-language summary, evidence, citations, status |
| Citation | The rule and knowledge passage a finding rests on | ruleId, chunkId, section label, source type |
| Action | An outbound step built from findings, such as a reminder email | actionId, action type, recipient, draft, findingIds, status |
| ApprovalDecision | One person's decision on one action | actionId, decision, userId, time, edited draft |
| TrajectoryEvent | One logged step of a session; the web app calls the trajectory the audit log | orgId, sessionId, seq, timestamp, actor, eventType, payload, latency, tokens |

**Packet status:** Uploaded → Reviewing → Needs approval → Done, or Failed.

**Finding types:** MISSING, EXPIRED, UNSIGNED, INCONSISTENT, plus LATE for a record dated after its deadline (proposed, see D9).

**Finding status:** PROPOSED → VERIFIED or REJECTED. A finding still rejected after the revision cap becomes UNVERIFIED and goes to the human.

**Action status:** PROPOSED → PENDING_APPROVAL → APPROVED → EXECUTED, or REJECTED, or ESCALATED after timeouts.

**Evidence:** documentId + page + quoted text. A MISSING finding has no quote; its evidence is the packet's document list.

## 3. Functional requirements — core

The core takes a packet in and returns verified, cited findings plus an approval-gated action list, logging every step. Section 11 draws the session flow.

| ID | Requirement | Priority | Acceptance check |
| --- | --- | --- | --- |
| FR-01 | Accept a packet from the web upload or the CLI into one organization, for a plugin that organization has enabled; both produce manifest.json plus document files (PDF, TXT, MD) | Must | A malformed packet, or one for a disabled plugin, is refused before any LLM call |
| FR-02 | Pick the plugin from the manifest's pluginId; unknown IDs fail fast | Must | One build reviews daycare and onboarding packets with no code change |
| FR-03 | Use the manifest's asOfDate for all date logic, never the system clock | Must | Same packet on a different day gives the same rule results |
| FR-04 | Extract text per page from every document before review | Must | Page text is stored with the session and logged |
| FR-05 | Evaluate appliesWhen for the plugin's requirements and the organization's added requirements; check only applicable ones | Must | A requirement whose condition is false yields no finding |
| FR-06 | Spawn one SessionActor per packet; it stops itself after returning the report | Must | No session actor remains after completion |
| FR-07 | Run sessions concurrently under a configurable limit | Should | Eval runs packets in parallel without passing the limit |
| FR-08 | Retrieve knowledge for the applicable requirements: the plugin's shared regulations plus the packet organization's own knowledge, nothing else | Must | Each retrieval logs its query, chunk IDs, scopes and scores |
| FR-09 | Reviewer gets findings from Claude through tool use, as a structured report validated against a JSON schema | Must | Invalid output is retried once, then the step fails with an ERROR event |
| FR-10 | Every finding carries type, requirementId, a plain-language summary, at least one citation, and evidence | Must | Schema validation rejects a finding missing any of these |
| FR-11 | Standard checks (presence, signature, expiry, deadline, consistency) run in code from requirements.yaml and org requirements; plugin rules cover the rest; all are Reviewer tools | Must | Each rule has a unit test that needs no LLM |
| FR-12 | Before the Judge call, code checks that each quote appears on the cited page and each citation resolves within the allowed scopes | Must | A fabricated quote or another org's chunk is rejected with no LLM call |
| FR-13 | Judge verifies each remaining finding in a separate Claude call (model configurable) and returns VERIFIED or REJECTED with a reason | Must | Every finding ends with exactly one final verdict event |
| FR-14 | Rejected findings go back to the Reviewer with the reason, at most 2 rounds | Must | After the cap the finding is UNVERIFIED and shown to the human, never dropped silently |
| FR-15 | Actions are built only from VERIFIED findings | Must | No action references an unverified finding |
| FR-16 | Each action type the plugin lists waits in ApprovalActor for a decision from a signed-in user of the packet's organization; unlisted types are denied | Must | No ACTION_EXECUTED event without an earlier APPROVED decision by a user of that organization |
| FR-17 | A pending approval sends a reminder after a set delay and escalates to the Org admin after N reminders; a timeout never approves | Must | Timer test shows REMINDER, then ESCALATED, and no execution |
| FR-18 | Approved actions run through an ActionExecutor; v1 writes emails to the organization's outbox, never sends | Must | Approving a reminder creates one outbox entry and one ACTION_EXECUTED event |
| FR-19 | The human can edit an action's draft before approving; the edit is logged | Should | The executed draft equals the last logged draft |
| FR-20 | Every LLM call, tool call, retrieval, verdict, approval step, action and error goes to TrajectoryLogger | Must | With a fake LLM, LLM_REQUEST events equal calls made |
| FR-21 | Trajectory events go to an append-only audit store, exportable as JSONL per session; LLM events record model ID, tokens and latency | Must | seq strictly increases; the export replays the session in order |
| FR-22 | A completed session stores its report (findings, actions, counts), exportable as report.json, and prints a Markdown summary in the CLI | Must | The exported report.json validates against its schema |
| FR-23 | A failed session still stores a partial report and its trajectory, with status FAILED | Must | A failing LLM client yields a FAILED report, not a hang |
| FR-24 | CLI for platform admins and developers: ingest (shared regulations), review (scripted, into a named organization) and eval (batch, in the evaluation organization; records actions, never executes them) | Must | All three commands run from a fresh clone |
| FR-25 | Packets, findings, actions and audit logs are stored in PostgreSQL and survive a restart; a session cut off by a restart shows as Failed with a retry option | Must | Restart mid-review: list intact, packet Failed, retry works |
| FR-26 | A review can be re-run; each run keeps its own report and audit log | Should | Two runs of one packet appear as two entries |

## 4. Organizations, accounts and isolation

Every request runs as a signed-in user inside one organization. Isolation holds at two levels: organizations never see each other's data, and plugins never see each other's rules or knowledge.

### Accounts and roles

| ID | Requirement | Priority | Acceptance check |
| --- | --- | --- | --- |
| AC-01 | Sign-in with email and password; passwords stored only as salted hashes (bcrypt or Argon2) | Must | No plain password in the database or logs |
| AC-02 | The first platform admin is created at first start from environment variables; no default password exists in the repo | Must | A fresh install without those variables refuses to start the web app |
| AC-03 | Platform admins create organizations and their first Org admin; Org admins create and manage users only in their own organization | Must | An Org admin cannot create or edit a user of another organization |
| AC-04 | Role checks on every API call: Staff cannot manage users, domains, knowledge, requirements or settings | Must | Staff calls to admin endpoints return 403 |
| AC-05 | Sessions expire after inactivity; sign-out ends the session | Must | An expired session redirects to sign-in |
| AC-06 | Org admins can disable a user; disabled users cannot sign in, and their history stays in the audit log | Should | A disabled user's sign-in fails; their past decisions still show |

### Tenant isolation

| ID | Requirement | Priority | Acceptance check |
| --- | --- | --- | --- |
| TI-01 | Every organization-owned table carries orgId; every query filters by the signed-in user's organization through one shared data-access layer, never ad hoc | Must | ArchUnit: web controllers reach data only through org-scoped stores |
| TI-02 | No endpoint accepts an orgId from the client; the organization always comes from the session | Must | API review and tests: no orgId request parameter exists |
| TI-03 | Uploaded files live under data/{orgId}/; every file read goes through the same organization check | Must | Requesting another organization's document returns 404 |
| TI-04 | Neo4j packet nodes and org knowledge chunks carry orgId; every graph and vector query filters by it | Must | Cross-organization tests on missingDocuments and searchKnowledge |
| TI-05 | Audit logs, the approvals queue, the outbox and live updates are per organization | Must | Organization B never sees or receives organization A's events |
| TI-06 | An automated isolation suite signs in as users of two organizations and tries every endpoint with the other's IDs | Must | Every cross-organization attempt fails; the suite runs in CI |
| TI-07 | Platform admins manage organizations but cannot read packet contents, findings or private knowledge | Should | Platform admin endpoints expose no packet or knowledge data |
| TI-08 | PostgreSQL row-level security on organization tables as a second guard | Could | Direct SQL as the app role cannot read another organization's rows |

### Plugin isolation

| ID | Requirement | Priority | Acceptance check |
| --- | --- | --- | --- |
| PI-01 | An organization can start reviews only for plugins its Org admin enabled; the upload screen lists only those | Must | The API refuses a packet for a disabled plugin |
| PI-02 | A review uses only its plugin's requirements, rules and shared regulations, plus its organization's knowledge for that plugin | Must | An onboarding review never retrieves daycare chunks or runs daycare rules |
| PI-03 | Plugins receive data only through plugin-api types; they never touch the database, Neo4j or the network themselves | Must | ArchUnit: plugin modules import no JDBC, Neo4j driver or HTTP client |
| PI-04 | Plugins are shared and stateless across organizations; organization-specific changes live in OrgRequirements, never in plugin code | Must | No plugin class holds per-organization state |
| PI-05 | A plugin's failure (exception or bad output) fails only that session, never other sessions or plugins | Must | Fault-injection test with a throwing rule |
| PI-06 | Each plugin JAR loaded from the plugins/ folder gets its own classloader | Could | Two plugins with conflicting library versions both load |

### Model connections

EnrollCheck pins no model (D18). Organizations that run their own models, such as models they trained in-house, connect them; organizations without one use the platform's default general model. A model that rejects sampling parameters never receives them.

| ID | Requirement | Priority | Acceptance check |
| --- | --- | --- | --- |
| LM-01 | The core calls models only through an LlmClient interface (messages, tools, JSON-schema output, returns a CompletionStage); no provider SDK is imported outside its adapter class | Must | ArchUnit test |
| LM-02 | A platform default model (provider, model ID, key) is set through environment variables by the platform admin; any organization without its own connection uses it. Default provider: Anthropic | Must | A fresh organization reviews a packet with no model setup |
| LM-03 | An Org admin can configure the organization's own connection per role (Reviewer, Judge): provider type, base URL, model ID, API key | Should | A review in that organization uses the configured model |
| LM-04 | Provider adapters: Anthropic (Must); OpenAI-compatible chat completions with tool calling (Should), which covers most self-hosted model servers | Must / Should | Each adapter passes the same contract tests |
| LM-05 | Each connection declares its capabilities (tool calling, JSON-schema output, accepted sampling parameters); adapters send only supported parameters | Must | Test: a model marked as rejecting sampling parameters never receives one |
| LM-06 | "Test connection" runs a capability check (one tool call and one schema-valid JSON reply) before a connection can be saved | Should | A model without tool calling cannot be saved |
| LM-07 | Organization API keys are encrypted at rest (key from an environment variable; a cloud key service later), never logged, never returned to the browser | Must once LM-03 exists | Keys appear in no response, log line or audit event |
| LM-08 | Organization base URLs must use HTTPS; private-network addresses need platform-admin approval | Should | A URL pointing at a private address is refused by default |
| LM-09 | An organization's packets go only to its own connection or the platform default; the audit log records provider and model ID on every LLM call | Must | Isolation suite: org A's review never calls org B's connection |

## 5. Web app

Staff and admins use EnrollCheck only through a web app in the browser; they never see the command line, JSON or YAML. After sign-in, everyone sees only their own organization, and the header always shows the user and organization.

| Screen | Who | What they do there | Priority |
| --- | --- | --- | --- |
| Sign-in | Everyone | Enter email and password | Must |
| Packets (home) | Staff, Org admin | See every packet with its status, domain, applicant and issue count; search and filter | Must |
| New packet | Staff, Org admin | Pick an enabled domain, fill a short applicant form, drag in documents, start the review | Must |
| Packet review | Staff, Org admin | Watch progress live, then read findings as plain-language cards with evidence and the rule behind each | Must |
| Approvals | Staff, Org admin | One queue of emails waiting for sign-off; read the draft, then approve, reject or edit | Must |
| Audit log | Staff, Org admin | A readable timeline of every step and decision for one packet; download the raw log | Must |
| Outbox | Staff, Org admin | Approved emails, labeled "simulated — not sent" | Should |
| Document viewer | Staff, Org admin | Open a document at the cited page, with the quoted text highlighted | Should |
| Users | Org admin | Add users, set roles, disable accounts | Must |
| Domains | Org admin | Turn installed plugins on or off for the organization | Must |
| Knowledge | Org admin | Upload the organization's own policy documents per domain, see indexing status, remove documents | Must |
| Requirements | Org admin | See each enabled domain's requirements; add or tighten requirements for the organization | Should |
| Settings | Org admin | Organization name, email sender name, escalation contact | Should |
| Model connection | Org admin | Connect the organization's own model per role, test the connection, or keep the platform default (LM-03, LM-06) | Should |
| Organizations | Platform admin | Create organizations and their first admin; see installed plugins and shared-regulation ingest status | Must |

| ID | Requirement | Priority | Acceptance check |
| --- | --- | --- | --- |
| UI-01 | The applicant form is built from the plugin's applicantFields, and the web app writes manifest.json itself | Must | A new plugin's form appears with no frontend change |
| UI-02 | Upload takes drag-and-drop of PDF, TXT and MD files or one zip, and checks type and size before accepting | Must | A .docx or oversized file is refused with a plain message |
| UI-03 | Staff may tag each document's type from the plugin's list, or leave it for the Reviewer to classify | Should | An untagged packet still reviews |
| UI-04 | Review progress updates live without a page refresh: current phase and elapsed time | Must | The phase on screen changes within 2 s of the session |
| UI-05 | Each finding card shows a type badge, one plain-language sentence, the requirement, the cited excerpt, and the evidence quote with document and page | Must | All parts present on every VERIFIED finding |
| UI-06 | UNVERIFIED findings sit in their own "Needs a human look" group | Must | Never mixed with verified findings |
| UI-07 | Staff can dismiss a finding as wrong, with a reason; the dismissal is logged | Should | The dismissal appears in the audit log |
| UI-08 | Approve, reject or edit a draft in one step; each decision records who made it and when | Must (edit: Should) | The audit log names the user behind every decision |
| UI-09 | Waiting approvals show their age; reminders and escalations appear as badges and a banner | Must | Timer test shows the reminder badge, then the escalated state |
| UI-10 | The audit log uses plain event names (for example "Judge rejected finding 3: quote not found"), with filters and a raw-JSON toggle | Must | Every trajectory event has a readable line |
| UI-11 | The frontend holds no domain words; every domain label comes from the plugin through the API | Must | The frontend passes the same deny-list check as the core |
| UI-12 | Errors are plain and actionable, with a retry button (for example "The review stopped because Claude did not respond. Try again.") | Must | A fault-injection run shows the message and retry works |
| UI-13 | Signed-out users see only the sign-in page | Must | Every other route redirects to sign-in |
| UI-14 | Each citation shows its source: "Regulation" for shared passages, "Your policy" for the organization's own | Must | Both labels appear in the demo |
| UI-15 | Admin screens are hidden from Staff, not just disabled | Must | A Staff session shows no admin navigation |

**Design and usability**

- One DESIGN.md at the repo root sets the visual language: a file picked from [VoltAgent/awesome-design-md](https://github.com/VoltAgent/awesome-design-md) (MIT), adapted with EnrollCheck's own name and colors, with its source noted (D14).
- Its tokens (colors, type, spacing) go into the Tailwind theme in M1, so screens never need restyling later.
- Plain words everywhere: "Audit log", not "trajectory"; "Needs approval", not "PENDING_APPROVAL".
- Works on laptops and tablets in current Chrome, Edge and Safari; WCAG 2.1 AA contrast; keyboard access for the core tasks.
- English interface, with all strings in one translation file so a Chinese version can follow (Could).
- Usability check (Should): two non-technical staff upload a packet, read the findings and approve a reminder unaided; what they stumble on goes into the final report.

**REST API.** Every path is scoped to the signed-in user's organization; none takes an orgId from the client.

| Method and path | Purpose |
| --- | --- |
| POST /api/auth/login, POST /api/auth/logout, GET /api/me | Sign-in, sign-out, current user and organization |
| GET /api/plugins | Domains enabled for the organization, with display names, applicant fields and document types |
| POST /api/packets | Upload documents plus the applicant form; starts a review |
| GET /api/packets | Packet list with status and issue counts |
| GET /api/packets/{id} | Report: findings, actions, status |
| GET /api/packets/{id}/events | Live progress (server-sent events) |
| GET /api/packets/{id}/audit | Audit log, paged; raw JSONL download |
| GET /api/packets/{id}/documents/{docId} | Document file for the viewer |
| POST /api/packets/{id}/rerun | Start a new review of the same packet |
| POST /api/packets/{id}/findings/{findingId}/dismiss | Dismiss a finding with a reason |
| GET /api/approvals | Waiting actions in the organization |
| POST /api/approvals/{actionId} | Approve, reject or edit; the server records the signed-in user |
| GET /api/outbox | Executed (simulated) emails |
| GET, POST /api/admin/users | Org admin: list and manage users |
| GET, PUT /api/admin/plugins | Org admin: enabled domains |
| GET, POST, DELETE /api/admin/knowledge | Org admin: organization policy documents |
| GET, POST /api/admin/requirements | Org admin: added or tightened requirements |
| GET, PUT /api/admin/settings | Org admin: organization settings |
| GET, POST /api/platform/organizations | Platform admin: organizations and their first admins |

## 6. Plugin contract

A domain is one plugin JAR implementing EnrollCheckPlugin from the thin enrollcheck-plugin-api module. The core finds plugins with Java's ServiceLoader and never imports plugin code. One installed plugin serves every organization that enables it.

```java
public interface EnrollCheckPlugin {
    String id();                                 // matches manifest pluginId
    RequirementSet requirements();               // parsed from requirements.yaml
    List<ReviewRule> rules();                    // checks beyond the core's standard ones
    Corpus corpus();                             // shared regulation passages with section labels
    Set<ActionType> actionsRequiringApproval();  // each with a draft template
    default BusinessCalendar calendar() { return BusinessCalendar.usFederal(); }
}
```

| Plugin supplies | Form | Used for |
| --- | --- | --- |
| requirements.yaml | Resource file | Display name, applicant form fields, document types and their fields, requirements, checks, conditions, citations |
| Custom ReviewRules | Java classes | Logic the standard checks cannot express |
| Shared regulation corpus | Markdown or text, one section label per passage | Chunking, embedding, citations for every organization |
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
    appliesWhen: always        # or e.g. { attribute: <applicant field id>, equals: <value> }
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

## 7. Domain plugins

Both plugins reach the same depth: requirements, rules, a cited corpus, a Neo4j graph, and 20–30 labeled packets each. Values marked "confirm" are taken from the corpus during the build, not from memory.

### daycare-ma — Massachusetts EEC childcare enrollment

| ID | Requirement | Checks | Finding types |
| --- | --- | --- | --- |
| DC-01 | Immunization record on file from a health care provider, with dates, or a valid exemption | presence, signature, custom (depth: D11) | MISSING, UNSIGNED, EXPIRED |
| DC-02 | Physician's exam form on file, signed, within its validity window (confirm) | presence, signature, expiry | MISSING, UNSIGNED, EXPIRED |
| DC-03 | Emergency contacts listed with name and phone, at least the minimum count (confirm) | presence, custom count | MISSING |
| DC-04 | Enrollment agreement signed by a parent or guardian | presence, signature | MISSING, UNSIGNED |
| DC-05 | Child's name and date of birth match across all documents | consistency | INCONSISTENT |

Applicant form: child name, date of birth, enrollment start date, parent or guardian name and email. Expiry applies to every document type that declares a validity period. Shared corpus: Massachusetts EEC licensing regulations (606 CMR 7.00), one passage per regulation section.

### onboarding-ma — Massachusetts employee onboarding

| ID | Requirement | Checks | Finding types |
| --- | --- | --- | --- |
| OB-01 | Form I-9 Section 1 completed and signed by the employee by the first day of work | presence, signature, deadline | MISSING, UNSIGNED, LATE |
| OB-02 | Form I-9 Section 2 completed and signed by the employer by the third business day after start | presence, signature, deadline | MISSING, UNSIGNED, LATE |
| OB-03 | Federal Form W-4 on file and signed | presence, signature | MISSING, UNSIGNED |
| OB-04 | Massachusetts Form M-4 on file and signed | presence, signature | MISSING, UNSIGNED |
| OB-05 | PFML notice given within 30 days of hire, with a signed acknowledgment or a record that the employee declined | presence, deadline, custom (signed or declined) | MISSING, UNSIGNED, LATE |
| OB-06 | New-hire report filed with DOR within 14 days of the first day of work | presence of a filing record, deadline | MISSING, LATE |
| OB-07 | Employee name and date of birth match across all forms | consistency | INCONSISTENT |

Applicant form: employee name, date of birth, first day of work, employee email. OB-01 is new in this spec: the proposal names only the Section 2 deadline, and USCIS also sets a day-one deadline for Section 1. Business-day counting (weekends, holidays) is confirmed from the I-9 instructions.

Shared corpus: USCIS Form I-9 instructions, IRS Form W-4 instructions, and Massachusetts DOR and DFML guidance on M-4, [new-hire reporting](https://www.mass.gov/how-to/report-new-hires) and the [PFML notice](https://www.mass.gov/info-details/informing-your-workforce-about-paid-family-and-medical-leave).

## 8. Knowledge layers

Knowledge has two layers. Shared regulations belong to a plugin and are the same for every organization; organization knowledge belongs to one organization, and no one else can retrieve it.

| Layer | Contents | Managed by | Retrievable by |
| --- | --- | --- | --- |
| Shared, per plugin | Public regulations and official guidance, such as 606 CMR 7.00 or the I-9 instructions | Platform admin, through ingest | Every organization that enabled the plugin |
| Organization, per org and plugin | The organization's own handbooks, policies and templates | Org admin, through the Knowledge screen | That organization only |

Shared regulations are stored once per plugin, not copied per organization: one update when a regulation changes, and no drift between customers. An organization's rules can only be stricter than the law, so organization requirements add or tighten, never loosen.

| ID | Requirement | Priority | Acceptance check |
| --- | --- | --- | --- |
| KL-01 | Org admins upload policy documents (PDF, TXT, MD) per domain; they are chunked and embedded with orgId and pluginId | Must | A new policy is retrievable in that organization's next review |
| KL-02 | Removing a policy document removes its chunks from retrieval | Must | A removed document never appears in later citations |
| KL-03 | Retrieval returns the plugin's shared chunks plus the organization's own chunks, never another organization's | Must | Org A never retrieves org B's policy; isolation suite covers it |
| KL-04 | Organizations may add requirements or tighten values (a shorter validity window, more contacts), each citing one of their own policy passages | Should | An org-added requirement produces findings only in that organization |
| KL-05 | An override that removes or loosens a plugin requirement is rejected when saved | Should | Saving a longer validity window than the plugin's fails with a plain message |
| KL-06 | Shared regulations are ingested only by platform admins; organizations cannot change them | Must | Org admin endpoints offer no write access to shared chunks |

## 9. Retrieval and graph (RAG and Neo4j)

Neo4j 5.x holds all knowledge chunks with embeddings in a vector index, plus a graph linking packets, documents, requirements, rules and knowledge. Anthropic offers no embedding model of its own ([docs](https://platform.claude.com/docs/en/build-with-claude/embeddings)), so the embedding model is a separate choice (D5).

| ID | Requirement | Priority | Acceptance check |
| --- | --- | --- | --- |
| KR-01 | Chunk each corpus by section (fallback: fixed size with overlap), with a stable chunkId and section label | Must | Re-ingesting the same corpus gives the same chunkIds |
| KR-02 | Embed chunks with a configurable embedding model and search them through a Neo4j vector index | Must | Top-k search returns chunkIds with scores |
| KR-03 | Filter every retrieval by plugin and by organization scope (Section 8) | Must | An onboarding query never returns a daycare chunk |
| KR-04 | Return each hit with its neighboring chunks (sentence-window retrieval) | Should | A hit arrives with its NEXT neighbors |
| KR-05 | Shared regulations change only through the ingest command; a review never changes knowledge nodes | Must | Knowledge node count is unchanged after an eval run |
| KR-06 | At packet load, the core writes the Packet, its Documents, and SUBJECT_TO edges to applicable requirements, all tagged with orgId | Must | The missing-documents query works on any loaded packet |
| KR-07 | The LLM reaches the graph only through named, parameterized queries that take orgId from the session; it never writes Cypher | Must | No tool accepts raw Cypher or an orgId argument |

| Node | Key properties | Relationships out |
| --- | --- | --- |
| Plugin | id | DEFINES → Requirement |
| Packet | packetId, orgId, asOfDate | FOR → Applicant; CONTAINS → Document; SUBJECT_TO → Requirement |
| Applicant | applicantId, orgId, attributes | — |
| Document | documentId, orgId, pageCount | OF_TYPE → DocumentType |
| DocumentType | id, label, fields | — |
| Requirement | id, description, checks, orgId (org-added only) | REQUIRES → DocumentType; CHECKED_BY → Rule; CITES → KnowledgeChunk |
| Rule | ruleId | — |
| KnowledgeChunk | chunkId, pluginId, scope, orgId, sourceType, section, text, embedding | NEXT → KnowledgeChunk |

Named queries the Reviewer can call: missingDocuments(packetId), requirementsFor(packetId), citationsFor(requirementId), searchKnowledge(text, k). The organization and plugin come from the session, never from the model. The proposal's multi-hop example, "which documents are still missing and under which rule", becomes:

```cypher
MATCH (p:Packet {packetId: $packetId, orgId: $orgId})-[:SUBJECT_TO]->(r:Requirement)-[:REQUIRES]->(t:DocumentType)
WHERE NOT EXISTS { (p)-[:CONTAINS]->(:Document)-[:OF_TYPE]->(t) }
OPTIONAL MATCH (r)-[:CITES]->(c:KnowledgeChunk)
  WHERE c.scope = 'shared' OR c.orgId = $orgId
RETURN r.id AS requirement, t.label AS documentType, collect(c.section) AS citations
```

## 10. Data storage

Three stores, each for what it does best. Data that belongs to one organization is partitioned by orgId in every store.

| Store | Holds | Isolation |
| --- | --- | --- |
| PostgreSQL | Organizations, users, roles, enabled plugins, settings, org requirements; packets, document metadata, findings, actions, approval decisions, review runs; audit events | orgId on every organization-owned table; one org-scoped data-access layer |
| Neo4j 5.x | Shared and organization knowledge chunks with the vector index; the requirement graph; packet subgraphs for graph queries | pluginId on everything; orgId on packets and organization chunks |
| File storage (local folder) | Uploaded packet documents and organization policy files | Paths under data/{orgId}/; files are served only after the organization check; the database stores paths, never file bytes |

| ID | Requirement | Priority | Acceptance check |
| --- | --- | --- | --- |
| DS-01 | The PostgreSQL schema is managed by Flyway migrations kept in the repo | Must | A fresh database reaches the current schema on first start |
| DS-02 | Audit events are insert-only: the app's database role has no UPDATE or DELETE on the audit table | Must | An attempted update fails in an integration test |
| DS-03 | The core uses storage through interfaces (PacketStore, AuditStore and so on); PostgreSQL versions live in enrollcheck-store, and tests or eval can use in-memory versions | Must | Core unit tests run with no database |
| DS-04 | Database calls from actors run on the dedicated blocking dispatcher or through an async driver | Must | No JDBC call on Akka's default dispatcher |
| DS-05 | PostgreSQL is the record of truth for packets and findings; Neo4j packet nodes can be rebuilt from it | Should | A rebuild command restores graph queries after packet nodes are wiped |
| DS-07 | Uploaded files are reached only through a FileStore interface (put, get and delete, keyed by orgId plus a key). v1 ships LocalFileStore, writing under data/{orgId}/; a later S3 store replaces it with one new class plus configuration | Must | Core and web code reach files only through FileStore (ArchUnit) |
| DS-06 | A documented backup and restore procedure covers PostgreSQL, Neo4j and the data folder | Could | The README describes and tests one restore |

## 11. Architecture

Seven actors run each review behind a thin web layer that signs users in and scopes every request to their organization. The Supervisor spawns one SessionActor per packet, which asks three workers in turn and sends actions to the ApprovalActor.

```mermaid
flowchart TB
    UI["Web app (staff and admins)<br/>sign-in · upload · findings · approvals · audit log"]
    WEB["Web layer<br/>sign-in and roles · REST API · live updates<br/>organization scope on every request"]
    CLI["CLI (platform admin, developer)<br/>ingest · eval"]
    REG["Plugin registry<br/>ServiceLoader lookup"]
    SUP["Supervisor<br/>one session per packet"]
    APR["ApprovalActor<br/>timers: remind, escalate<br/>approved → outbox"]
    SES["SessionActor<br/>per-session child, stops itself<br/>retrieve → review → judge → approve<br/>supervises its workers (backoff)"]
    TRJ["TrajectoryLogger<br/>every step, append-only"]
    RET["Retriever<br/>vector search + named graph queries<br/>plugin and organization scope"]
    REV["Reviewer<br/>Claude tool loop → findings<br/>rules + retrieval as tools"]
    JDG["Judge<br/>code check, then Claude verdict<br/>≤ 2 revise rounds"]
    PG[("PostgreSQL<br/>accounts · packets · findings · audit log")]
    FS[("File storage<br/>uploads per organization")]
    NEO[("Neo4j 5.x<br/>knowledge · graph · vector index")]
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
    SES -->|ask| RET
    SES -->|ask| REV
    SES -->|ask| JDG
    JDG -->|rejected| REV
    WEB --> PG
    WEB --> FS
    SES --> PG
    TRJ --> PG
    RET --> NEO
    REV --> CLA
    JDG --> CLA

    classDef main stroke-width:3px
    classDef ext stroke-dasharray:4 3
    class SES main
    class PG,FS,NEO,CLA ext
```

*Solid arrows: ask, message or data access (every ask has a timeout). Dotted: tell or live update. Dashed boxes: external systems and stores. External calls return a CompletionStage, piped back with pipeToSelf. Every actor tells TrajectoryLogger.*

Each course concept must be visible in code and covered by a test or the demo. The README maps each one to its class.

| Course concept | Where in EnrollCheck | Shown by |
| --- | --- | --- |
| Typed Behaviors, explicit protocols | Every actor; messages are Java records under one sealed interface per actor | No untyped receive anywhere |
| Behavior switching | SessionActor returns a new Behavior per phase | Unit test walks every phase with the fake LLM |
| Per-session child actor | One SessionActor per packet, stopped when its report is stored | No session actor left after completion |
| Ask from outside an actor | The web layer and CLI submit packets and read status with AskPattern.ask | API test and demo |
| Request-response with ask | Session asks Retriever, Reviewer and Judge, each with a configurable timeout | A timeout becomes an ERROR event, not a hang |
| Adapted response | Approval decisions reach the session through a message adapter | Approval unit test |
| Generic response wrapper | Workers answer with StatusReply: a result or a validation error | Invalid-output test |
| Fire-and-forget | Every actor tells TrajectoryLogger | Trajectory complete, no replies awaited |
| pipeToSelf | Claude, Neo4j and database CompletionStages in the workers and TrajectoryLogger | No blocking call in actor code |
| Timers | ApprovalActor reminders (fixed delay) and escalation (single timer) | Timer test with short delays |
| Supervision | Workers restart with backoff on client failure, then escalate | Fault-injection test |
| Cluster (D8) | Single-node cluster, Supervisor as cluster singleton, no sharding | Starts with cluster config |

## 12. Non-functional requirements

Safety, isolation and traceability come first: no unapproved action, no data crossing organizations, no unsupported finding, and a complete trail for every session.

| ID | Area | Requirement | Acceptance check |
| --- | --- | --- | --- |
| NFR-01 | Safety | No outbound action runs without an APPROVED decision; timeouts and errors never approve | A check over every eval trajectory finds zero violations |
| NFR-02 | Grounding | A finding is VERIFIED only if its citation resolves within the allowed scopes and its quote is found on the cited page | The citation validator passes on every VERIFIED finding |
| NFR-03 | Traceability | Each finding links to the trajectory seq numbers of the LLM calls, tool calls and passages behind it | The report lists seq numbers per finding |
| NFR-04 | Reliability | Claude, Neo4j and database calls retry with exponential backoff on transient errors (max 3 attempts), then the session fails cleanly | Fault-injection test with a failing fake client |
| NFR-05 | Non-blocking | No blocking I/O on Akka's default dispatcher: async clients with pipeToSelf, or a dedicated blocking dispatcher | Dispatcher declared in config; no blocking call in actor code |
| NFR-06 | Bounded cost | Per-session caps on LLM calls and tool steps (configurable); tokens logged per call | Hitting a cap ends the session with BUDGET_EXCEEDED |
| NFR-07 | Reproducibility | Provider, model ID and the settings actually sent are recorded on every call; prompts are versioned in the repo with a prompt hash recorded per run; asOfDate comes from the manifest; the test-set generator is seeded; raw LLM responses are kept in the audit log | Eval output records provider, model ID, settings, prompt hash and config hash |
| NFR-08 | Privacy | Synthetic data only; the data folder is git-ignored; secrets come only from environment variables | CI fails on a committed .env file or key pattern |
| NFR-09 | Testability | CI runs with a scripted fake LLM and needs no API key; PostgreSQL and Neo4j tests use Testcontainers; frontend unit tests plus one browser test of the staff flow | GitHub Actions passes with no secrets set |
| NFR-10 | Portability | The core and frontend hold no domain vocabulary; the core has no plugin dependency | ArchUnit test and deny-list check pass in CI |
| NFR-11 | Performance | Review time per packet is measured per configuration; no hard target in v1 | Eval summary reports mean and max time |
| NFR-12 | Usability | The core staff tasks need no training | Usability check in Section 5 |
| NFR-13 | Web security | Session cookies HttpOnly and SameSite, CSRF protection on writes, uploads checked by type and size, localhost by default, no secret ever sent to the browser | Security tests for each item; the API key appears in no response |
| NFR-14 | Startup | One command (docker compose up) starts PostgreSQL, Neo4j and the app; staff only open a link | README quick start works on a clean machine with Docker |
| NFR-15 | Isolation | No data, file, knowledge chunk or live event crosses organizations | The isolation suite (TI-06) passes in CI |

## 13. Deployment readiness

EnrollCheck will later run as a non-commercial test deployment on the public internet (target: AWS), with synthetic data only (D19). It is not deployed in this course. These rules lock in now every structural choice that would be expensive to change once real organizations and data exist, so the later move is configuration and infrastructure work, not a rewrite. CLAUDE.md carries the same rules for every change; docs/deployment.md describes the intended AWS shape.

| ID | Requirement | Priority | Milestone | Acceptance check |
| --- | --- | --- | --- | --- |
| DR-01 | Config profiles local, test and prod; all settings from environment variables; prod refuses to start with any missing setting | Must | M1 | Starting the prod profile without a required variable fails with a clear message |
| DR-02 | UUID primary keys and UTC timestamptz columns in every table | Must | M1 | Schema review; no serial IDs exposed in any URL |
| DR-03 | Sign-in sessions stored in PostgreSQL (for example Spring Session JDBC), so restarts keep users signed in and a second instance would work | Must | M1 | Restart the app; a signed-in browser stays signed in |
| DR-04 | Health endpoints: liveness, and readiness that checks PostgreSQL and Neo4j | Must | M1 | Readiness fails when the database is down |
| DR-05 | A multi-stage Dockerfile for the app: non-root user, health check, image tagged with the git SHA in CI | Must | M1 | CI builds the image; the container passes its health check |
| DR-06 | Graceful shutdown: stop taking new reviews, mark in-flight sessions Failed with a retry option, close pools (Akka CoordinatedShutdown plus Spring shutdown) | Must | M1 | A shutdown test leaves no session stuck in Reviewing |
| DR-07 | JSON logs on stdout with requestId and orgId; no document text, secrets or tokens in logs | Must | M1 | A log test scans output for known secret and document strings |
| DR-08 | Behind a reverse proxy: honor X-Forwarded headers through config; cookies get the Secure flag in prod; HSTS and a Content Security Policy in prod | Must | M1 | Prod-profile test checks cookie flags and response headers |
| DR-09 | EncryptionService interface for secrets at rest (organization API keys); v1 uses a key from an environment variable, a cloud key service later | Must | M1 | No crypto key or cipher code outside the EncryptionService adapter |
| DR-10 | Notifier interface for system email (escalations, later password reset); v1 writes to the outbox, never sends | Must | M1 | No SMTP or email SDK outside the Notifier adapter |
| DR-11 | Pending approvals and their due times live in PostgreSQL; after a restart the ApprovalActor reloads them and re-arms its timers | Must | M3 | Restart with a pending approval; the reminder still fires |
| DR-12 | Organization knowledge indexing runs as a background job with status in the database, not inside the upload request | Must | M4 | Uploading a large policy returns at once; status moves from Indexing to Ready |
| DR-13 | Uploads: size limits, file type checked by content (not by extension), served with Content-Disposition: attachment, and a no-op scan hook where malware scanning can plug in later | Must | M1 | A renamed executable is refused; the scan hook is called on every upload |
| DR-14 | Sign-in attempt limiting per account and per IP | Should | M3 | Repeated failures lock out temporarily |
| DR-15 | Per-organization usage counters (reviews, LLM tokens per month) recorded from the audit data, to watch LLM spending now and support quotas or billing later | Should | M3 | Usage per organization can be queried |
| DR-16 | Organization offboarding: export and delete all of one organization's data (database rows, Neo4j nodes, files) | Could | M5 | Deleting a test organization leaves no rows, nodes or files with its orgId |
| DR-17 | Organization time zone setting; dates shown in it, stored in UTC | Should | M3 | The same event shows local time per organization |
| DR-18 | Seed data, demo organizations and the evaluation organization load only in the local and test profiles | Must | M1 | The prod profile starts with no demo data |

## 14. Evaluation

The harness runs three configurations on both plugins' test sets and reports precision, recall, unsupported-claim rate and time per packet. Eval runs in a dedicated evaluation organization with no private knowledge, so results measure the plugins alone. It runs on the platform default model (LM-02); comparing a second model is a Could. The usability check (Section 5) is reported separately.

**Test sets**

- 20–30 synthetic packets per plugin, no real personal data (default 25, see D2).
- Built by a seeded generator: clean templates plus injected defects (drop a document, backdate a form, blank a signature, misspell a name), so labels are known by construction.
- At least 20% of packets are clean, to measure false positives.
- Each finding type appears in at least 3 packets per plugin; some packets carry several issues.
- Ground truth per packet in expected.json: a list of {requirementId, type, documentId?}, with a hand-checked sample.

| Config | Reviewer receives | Verification | Shows |
| --- | --- | --- | --- |
| 1 · LLM only | Packet text and the requirement list in the prompt; no tools | None | Baseline |
| 2 · LLM + RAG + graph | Tools: knowledge search, graph queries, rule runner | None | What grounding adds |
| 3 · Full system | Same as config 2 | Code pre-check, Judge, revision loop | What verification adds |

**Metrics**

- Match: a reported finding matches an expected issue when requirementId and type agree, plus documentId when the label names one. Each expected issue matches at most once.
- Precision = matched findings ÷ reported findings. Recall = matched expected issues ÷ expected issues.
- A claim is supported when its citation resolves (ruleId in the plugin, chunkId in an allowed scope) and, unless MISSING, its quote appears on the cited page. Unsupported-claim rate = unsupported ÷ reported.
- Time = wall clock from session start to report, plus tokens per packet.
- Config 3 counts VERIFIED findings; UNVERIFIED ones are reported as a separate count.

Config 3's code pre-check pushes its structural unsupported rate near zero by design. To test real support, hand-check 30 random findings per configuration: does the cited passage actually back the finding?

Output: results.csv (one row per packet and configuration) and summary.md (one table per plugin, plus a per-type breakdown). Model outputs are not deterministic, so config 3 runs with --repeat 3 on both plugins and reports mean and range; the other cells run once by default (--repeat 3 works for any cell). Portability is logged in docs/core-changes.md, target zero entries.

## 15. Repository, build and deliverables

One public GitHub repository, Reins-EnrollCheck, Maven multi-module, with CI that builds and tests everything without secrets. This spec goes into the repo as docs/requirements.md.

| Module | Contains | Depends on |
| --- | --- | --- |
| enrollcheck-bom | Versions of all modules and key libraries | — |
| enrollcheck-plugin-api | EnrollCheckPlugin, ReviewRule and data types only; semantic versioning | — |
| enrollcheck-plugin-testkit | Fake LLM, plugin loader, run-one-packet harness | plugin-api |
| enrollcheck-core | Actors, protocols, standard checks, Claude, Neo4j and embedding clients, store interfaces, trajectory, report | plugin-api |
| enrollcheck-store | PostgreSQL implementations of the store interfaces, Flyway migrations | core |
| enrollcheck-web | Sign-in and roles, REST API, live updates; serves the built frontend | core, store |
| frontend/ | React + TypeScript + Vite + Tailwind source, built into enrollcheck-web | — |
| enrollcheck-cli | ingest, scripted review, eval harness, test-set generator | core, store |
| plugin-stub | One-rule plugin for core and web tests | plugin-api |
| plugin-daycare-ma | requirements.yaml, rules, shared EEC corpus, Neo4j seed data, labeled test set | plugin-api; testkit (test) |
| plugin-onboarding-ma | Same for onboarding | plugin-api; testkit (test) |

**Build rules**

- Java 21 (records and sealed interfaces for message protocols), unless the course's Akka version needs 17.
- Akka Typed version pinned to the course setup; CI must resolve it without local-only credentials.
- Maven builds the frontend too, so one mvn package produces the whole app; CI installs a Node LTS release.
- PostgreSQL, Neo4j 5.x and the app run through docker compose; integration tests use Testcontainers.
- Settings and secrets only from environment variables: the platform default model (ENROLLCHECK_LLM_PROVIDER, ENROLLCHECK_LLM_MODEL and its settings), the file-storage root (ENROLLCHECK_DATA_DIR), ANTHROPIC_API_KEY, POSTGRES_URL, POSTGRES_USER, POSTGRES_PASSWORD, NEO4J_URI, NEO4J_USER, NEO4J_PASSWORD, the first platform admin's email and password, plus an embedding key if D5 needs one.
- The existing CI stays (build workflow, Dependabot, CodeQL, branch ruleset); add frontend lint, unit tests, the isolation suite and the browser test of the staff flow.

| Deliverable | Contents | Done when |
| --- | --- | --- |
| Source on GitHub | The modules above, unit, integration, isolation and browser tests, CI | CI is green on main |
| README | Architecture, one-command quick start, how to write a plugin, course concept → class map | A new reader runs the demo from the README alone |
| User guide | Short, with screenshots: staff part (upload, findings, approve, audit log) and admin part (users, domains, knowledge) | A staff member and an admin each follow it without help |
| Final report | Design rationale, results for both plugins, isolation design, usability notes, core-change log, lessons learned | Its result tables come straight from summary.md |
| Live demo | Two organizations in the browser: review, approve, audit log, and a failed attempt to see the other organization's data, with no code change between domains | The docs/demo.md script runs end to end |

## 16. Plugin extraction readiness

Both plugins stay in this repo until the course is submitted, then move to their own repos. Until then they are written so the move is mechanical, with no refactoring.

| ID | Rule now | Priority | Check |
| --- | --- | --- | --- |
| PX-01 | Plugins depend only on enrollcheck-plugin-api, plus enrollcheck-plugin-testkit in test scope; never on core internals | Must | ArchUnit test |
| PX-02 | All plugin assets (requirements.yaml, rules, shared corpus, Neo4j seed data, labeled test set) live inside the plugin module; no references to sibling modules or repo-root files | Must | Each plugin builds and tests with only api, testkit and the BOM |
| PX-03 | Plugin poms take versions from enrollcheck-bom, not from private parent-pom settings | Must | A plugin pom builds when copied out with only the BOM |
| PX-04 | enrollcheck-plugin-api follows semantic versioning; every breaking interface change gets a major version and an entry in docs/decisions | Must | Version bump and decision entry on every breaking api change |
| PX-05 | The web app and CLI can also load plugin JARs from a plugins/ folder | Could | Dropping the stub JAR into plugins/ makes it available to enable on the Domains screen |

This rule goes into CLAUDE.md so the coding agent follows it from the start:

```markdown
## Plugin extraction readiness (decision)
Plugins will later move to their own repositories. Until then, keep them extractable:
- Plugins depend only on enrollcheck-plugin-api and (test scope) enrollcheck-plugin-testkit. Never import core internals. Enforce with ArchUnit.
- All plugin assets (requirements.yaml, rules, regulation corpus, Neo4j seed data, labeled test set) live inside the plugin module. No references to sibling modules or repo-root files.
- Plugin poms get versions from enrollcheck-bom, not from private parent-pom configuration.
- enrollcheck-plugin-api follows semantic versioning; any breaking interface change is recorded in docs/decisions.
```

Extraction steps, after course submission:

1. Publish enrollcheck-plugin-api, enrollcheck-plugin-testkit and enrollcheck-bom to Maven Central under io.github.dbaa21, or through JitPack. Avoid GitHub Packages here: its Maven registry needs a token even for public packages, which blocks outside users.
2. Extract each plugin with its history: git filter-repo --subdirectory-filter plugin-daycare-ma, then the same for plugin-onboarding-ma.
3. Keep plugin-stub in the main repo for tests; the app loads plugins from the plugins/ folder or as Maven dependencies.
4. Give each plugin repo a slim CI (build, CodeQL, Dependabot) generated from a template repository.
5. Optional: an enrollcheck-plugin-template repo showing a third-party plugin built elsewhere and dropped in as a JAR.

## 17. Milestones and acceptance criteria

Five milestones, each ending in a demoable system. Isolation is built in from M1, because adding it later means touching every query. Dates wait on the final deadline (D1).

1. **M1 · Skeleton end to end.** BOM, plugin-api, testkit, store with Flyway migrations, sign-in with roles, orgId on every table (one seeded organization), core actors with a stub Judge and an auto-approver, fake LLM, LlmClient with the Anthropic adapter and the platform default model (LM-01, LM-02, LM-05, LM-09), uploads through FileStore (DS-07), deployment readiness (DR-01 to DR-10, DR-13, DR-18), plugin-stub, REST API, and a bare page that uploads a stub packet and shows its report; DESIGN.md tokens wired into the Tailwind theme.
    - Done when: a signed-in user uploads a stub packet in the browser and sees its report, the CLI path works, one real Claude call succeeds, and CI is green.
2. **M2 · daycare-ma.** requirements.yaml with applicant fields, rules, shared EEC corpus ingested, Neo4j graph, real Claude Reviewer with tools, 20–30 labeled packets; New packet, Packet review and Domains screens.
    - Done when: a daycare packet is uploaded through the form and its findings read in the browser; configs 1 and 2 run on the daycare test set.
3. **M3 · Judge, approvals and audit.** Code pre-check, real Judge with the revision loop, ApprovalActor with timers and escalation, outbox; Approvals, Audit log, Outbox and Users screens; pending approvals that survive a restart (DR-11), sign-in attempt limiting (DR-14), usage counters (DR-15), organization time zones (DR-17).
    - Done when: all three configs run on daycare-ma, the timer test passes, and every approval in the audit log names its user.
4. **M4 · onboarding-ma, second organization, isolation.** Onboarding plugin at full depth; a second organization; organization knowledge upload and retrieval, indexed as a background job (DR-12); Knowledge and Organizations screens; the isolation suite.
    - Done when: the three-way evaluation runs on both plugins, the isolation suite passes, an organization's policy is cited only in its own reviews, and no frontend edit was needed for the new domain.
5. **M5 · Polish and usability.** Document viewer, organization requirements (KL-04, KL-05), Settings screen, Model connection screen with per-organization connections (LM-03), the OpenAI-compatible adapter (LM-04), Test connection (LM-06), encrypted keys (LM-07) and the base-URL rule (LM-08), organization offboarding (DR-16), visual polish against DESIGN.md, user guide, usability check with two staff, demo script.
    - Done when: two staff complete the core tasks unaided and the two-organization browser demo runs end to end.

If time runs short, cut in this order: quote highlighting, draft editing (FR-19), the Settings screen, organization requirements (KL-04, KL-05), repeated eval runs, sentence-window retrieval (KR-04), row-level security (TI-08), deeper immunization checks (D11).

## 18. Out of scope

v1 leaves out anything that touches real people, real systems or public hosting.

- Real personal data, real packets from the centers, and real email or SMS sending.
- Public hosting and cloud deployment; the app runs on one machine through docker compose.
- Self-signup, password-reset emails, single sign-on, billing and subscriptions; admins create accounts.
- Phone-sized layouts; the web app targets laptops and tablets.
- OCR of scanned or handwritten pages, and image documents (unless D3 changes).
- Checking the identity documents behind Form I-9 (Lists A, B, C) or E-Verify.
- Legal advice or a compliance guarantee; findings are review aids for staff.
- Cluster sharding and multi-node deployment.
- Akka Persistence for in-flight sessions: a session cut off by a restart is marked Failed and re-run.
- Fine-tuning any model.
- Commercial use, actually deploying to the internet, infrastructure-as-code, autoscaling, and running more than one app instance stay out of scope for the course. The deployment readiness rules (Section 13) only keep them possible.
- Per-organization embedding models: embeddings stay platform-wide (D5), because shared and organization knowledge vectors must come from the same embedding model.
- The plugin extraction itself (Section 16), which happens after course submission.

## 19. Open decisions

D6, D7, D12, D15, D17, D18 and D19 are settled. Each open decision has a recommended default; once settled, it moves into the sections above.

| # | Decision | Options | Recommended default |
| --- | --- | --- | --- |
| D1 | Final deadline and milestone dates | — | Needed from you |
| D2 | Course expectations for evaluation format and test-set size | — | Ask the instructor; plan 25 packets per plugin meanwhile |
| D3 | Packet input format | (a) manifest + text-based PDF, TXT, MD, with text extracted locally (Apache PDFBox); (b) also send PDFs and images straight to Claude | (a): quotes can be checked in code |
| D4 | LLM client library | (a) the official [Anthropic Java SDK](https://platform.claude.com/docs/en/cli-sdks-libraries/sdks/java); (b) Spring AI, which the course LLM lecture names for use with Akka | (a): its async client returns CompletableFuture for pipeToSelf, and a hand-run tool loop logs every call. Switch to (b) if the course grades Spring AI use; D13 (a) makes that easy |
| D5 | Embedding model | (a) local in-process model (e.g. all-MiniLM-L6-v2 via ONNX); (b) Voyage AI API; (c) another hosted API | (a): free, offline, works in CI |
| D6 | Human interface | — | **Decided:** web app for staff and admins (Section 5); CLI for platform admins and developers |
| D7 | Repository | — | **Decided:** one public repo, Reins-EnrollCheck; plugins move out after submission (Section 16) |
| D8 | Cluster setup | (a) plain local ActorSystem; (b) like the midterm: single node, singleton supervisor, no sharding | (b) |
| D9 | Finding type for missed deadlines | Add LATE, or fold deadlines into EXPIRED | Add LATE |
| D10 | What config 1 includes | Pure LLM (no tools, no rules), or LLM plus rule results | Pure LLM baseline |
| D11 | daycare-ma values | Immunization depth (presence, provider signature, dates vs full dose-by-age schedule); exam validity window; minimum emergency contacts | Presence + signature + dates; you supply the window and the count |
| D12 | Nonresident-alien withholding form | — | **Decided:** No M-4A exists; OB-04 applies to every employee |
| D13 | Web stack | (a) Spring Boot with Spring Security and Flyway, hosting the ActorSystem, plus React, TypeScript, Vite and Tailwind; (b) Akka HTTP with the same frontend; (c) server-rendered pages | (a): a stack the author already knows, with sign-in, uploads, migrations and live updates built in, and it keeps Spring AI open |
| D14 | Design guidance | One DESIGN.md from awesome-design-md as the single visual language, e.g. Notion, Mintlify, Stripe or Wise | Your pick; a light, reading-friendly style suits document-heavy screens |
| D15 | Sign-in | — | **Decided:** local accounts with Platform admin, Org admin and Staff roles; Must |
| D16 | Organization requirements | (a) organizations may add or tighten requirements, never loosen; (b) organization knowledge only, no requirement changes | (a) as a Should |
| D17 | Data storage | — | **Decided:** PostgreSQL for application data, Neo4j for knowledge and graph, a per-organization folder for files (Section 10) |
| D18 | Model choice | — | **Decided:** No pinned model. Platform default model plus optional per-organization connections (LM-01 to LM-09) |
| D19 | Deployment readiness | — | **Decided:** Deployment readiness rules (CLAUDE.md) and DR-01 to DR-18; a non-commercial test deployment with synthetic data only comes after the course |

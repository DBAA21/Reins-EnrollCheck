<p align="center">
  <img src="docs/assets/readme/banner.svg" alt="EnrollCheck pixel-art banner: a stack of documents under a magnifying glass, with the status chips Missing, Expired and Verified. Document packet review you can check." width="100%" />
</p>

<div align="center">

### Document packet review you can check.

**Every finding cited and verified. Every outbound step approved by a person.**

<a href="https://github.com/DBAA21/Reins-EnrollCheck/actions/workflows/ci.yml"><img src="https://github.com/DBAA21/Reins-EnrollCheck/actions/workflows/ci.yml/badge.svg" alt="CI status" /></a>
<img src="https://img.shields.io/badge/java-21-1a1a1a" alt="Java 21" />
<img src="https://img.shields.io/badge/akka%20typed-2.6.21-553c9a" alt="Akka Typed 2.6.21" />
<img src="https://img.shields.io/badge/LLM-Claude%20API-793400" alt="Claude API" />
<img src="https://img.shields.io/badge/status-course%20project-0b4f8a" alt="Status: course project" />
<img src="https://img.shields.io/badge/license-MIT-1a6332" alt="License: MIT" />

[Quickstart](#quickstart) · [How a review works](#how-a-review-works) · [Architecture](#architecture) · [Write a plugin](#write-a-plugin) · [Evaluation](#evaluation) · [Docs](#documentation)

</div>

EnrollCheck reviews one **document packet** (an applicant's forms, records and signatures) against a set of
**requirements**, and tells staff what is missing, expired, late, unsigned or inconsistent. It is built for small
organizations that check paperwork by hand today and cannot afford an AI that guesses.

So nothing reaches a person unsupported: **each finding carries the quote it rests on and the rule or regulation
passage it cites**, a second model double-checks it, and **no email or other outbound action runs until a signed-in
person approves it**. Every step goes to an append-only audit log.

EnrollCheck itself knows nothing about any one field of paperwork. **Domain knowledge lives in plugins**, and each
organization turns on the domains it needs and works only with its own data.

<p align="center">
  <img src="docs/assets/readme/review.png" alt="The packet review screen: two status chips say the applicant needs to provide 3 documents and staff need to decide on 1 issue. An issue the second check still disagrees with is shown first, with its regulation citation, masked date-of-birth evidence on two pages, and the second check's reason." width="100%" />
</p>
<p align="center"><sub>The packet review screen: who has to act, each issue with its citation and evidence, and the issues the second check still disputes shown first. All data is synthetic.</sub></p>

<details>
<summary><kbd>Contents</kbd></summary>

- [What it is, and what it is not](#what-it-is-and-what-it-is-not)
- [How a review works](#how-a-review-works)
- [A tour of the web app](#a-tour-of-the-web-app)
- [Architecture](#architecture)
- [Organizations and isolation](#organizations-and-isolation)
- [Write a plugin](#write-a-plugin)
- [Evaluation](#evaluation)
- [Quickstart](#quickstart)
- [Repository layout](#repository-layout)
- [Status](#status)
- [Documentation](#documentation)
- [License](#license)

</details>

## What it is, and what it is not

| EnrollCheck is | EnrollCheck is not |
| --- | --- |
| A **multi-tenant** web app: organizations sign in, enable domains and see only their own packets, findings, audit logs and policies | A system of record. It reviews packets; it does not replace the organization's files |
| A **domain-free core** on Akka Typed, with all domain rules, regulations and templates in plugins | A legal opinion. Findings point to the regulation passage so a person can decide |
| A **human-in-the-loop** reviewer: findings are verified, actions wait for approval, timeouts never approve | An email robot. Approved drafts go to the organization's outbox; nothing is sent on its own |
| **Model-agnostic** behind one `LlmClient`: the platform default, or the organization's own Anthropic or OpenAI-compatible model | Hosted. It is a course project you run yourself; the [deployment notes](docs/deployment.md) describe the later shape |

## How a review works

<p align="center">
  <img src="docs/assets/readme/pipeline.svg" alt="Seven steps: packet, retrieve, review, pre-check, judge, approve, outbox. Rejected findings go back from the judge to the reviewer for at most two rounds. A person approves every outbound action. Every step is logged to an append-only trajectory." width="100%" />
</p>

1. **Packet.** Staff upload the documents and fill in a short form. The form's fields come from the plugin, not from
   the frontend. All date logic uses the packet's *as-of date*, never the system clock, so a review is repeatable.
2. **Retrieve.** Only the requirements that apply to this applicant are checked. For those, the retriever pulls the
   plugin's shared regulations **plus this organization's own policies**, and nothing from any other organization.
3. **Review.** The reviewer model reads the page text in a tool loop. Standard checks (presence, signature, expiry,
   deadline, consistency) and the plugin's own rules run **in code** as tools; the model returns a schema-validated
   report.
4. **Pre-check.** Before any second model call, code confirms that every quote really appears on the cited page and
   every citation resolves inside the allowed scopes. A fabricated quote is dropped without spending a token.
5. **Judge.** A separate model call verifies each remaining finding. Rejected findings go back to the reviewer with
   the reason, **at most two rounds**; a finding still disputed after that is shown to a person, never dropped.
6. **Approve.** Actions, such as a request for missing documents, are built only from verified findings and wait for a
   signed-in person of the same organization. Reminders follow, then escalation to the Org admin. **A timeout never
   approves.**
7. **Outbox.** The approved (and possibly edited) draft is written to the organization's outbox.

```mermaid
stateDiagram-v2
    direction LR
    [*] --> PROPOSED
    PROPOSED --> PENDING_APPROVAL
    PENDING_APPROVAL --> APPROVED: a person approves (may edit)
    PENDING_APPROVAL --> REJECTED: a person rejects
    PENDING_APPROVAL --> ESCALATED: reminders run out
    ESCALATED --> APPROVED: Org admin approves
    ESCALATED --> REJECTED: Org admin rejects
    APPROVED --> EXECUTED: written to the outbox
    EXECUTED --> [*]
    REJECTED --> [*]
```

<sub>Action lifecycle. There is no edge from a timer to <code>APPROVED</code>: the audit suite checks that no
<code>ACTION_EXECUTED</code> event exists without an earlier approval by a user of that organization.</sub>

## A tour of the web app

The staff app follows one rule from [DESIGN.md](DESIGN.md): **color is reserved for status and says who has to act**,
and an icon and a label always say which status it is. Sensitive values such as dates of birth stay masked until shown.

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/assets/readme/approvals.png" alt="The Approvals screen: a document request waiting for approval, with its recipient, subject, a plain-language draft listing the two missing items, and a note that it escalates at 3:18 PM." />
      <p><b>Approvals.</b> Every outbound draft waits here. Staff read it, edit it, approve or reject it. Reminders and
      escalation run on timers that survive a restart.</p>
    </td>
    <td width="50%" valign="top">
      <img src="docs/assets/readme/audit.png" alt="The Audit log screen: a time-ordered list of review steps, from review started, documents read and regulations searched, to issue found, second check and document request proposed." />
      <p><b>Audit log.</b> The trajectory in plain words: every model call, tool step, retrieval, verdict and approval
      in order, with the raw event one click away and a JSONL export.</p>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/assets/readme/knowledge.png" alt="The Org admin's Knowledge screen: policy documents per checklist, each Ready with a passage count, or Couldn't index with a reason." />
      <p><b>Organization knowledge.</b> Org admins add their own handbooks and policies per domain. Reviews cite them
      as "Your policy", and no other organization can retrieve them.</p>
    </td>
    <td width="50%" valign="top">
      <p><b>Also in the app</b></p>
      <ul>
        <li>New packet: an upload form built from the plugin's declared fields</li>
        <li>Document viewer with evidence highlights and masking</li>
        <li>Outbox of approved drafts</li>
        <li>Org admin: users, enabled checklists, organization requirements (stricter only, never looser), settings,
            model connection</li>
        <li>Platform admin: organizations and offboarding</li>
      </ul>
      <p>The <a href="docs/user-guide.md">user guide</a> walks through each screen.</p>
    </td>
  </tr>
</table>

## Architecture

Seven actors run each review behind a thin web layer that signs users in and scopes every request to their
organization. The supervisor spawns **one `SessionActor` per packet**, which asks three workers in turn, sends actions
to the `ApprovalActor`, and stops itself once the report is stored.

```mermaid
flowchart TB
    UI["Web app<br/>staff · Org admins · platform admins"]
    CLI["CLI<br/>ingest · review · eval"]
    WEB["Web layer<br/>sign-in and roles · REST API<br/>orgId always from the session"]
    REG["Plugin registry<br/>ServiceLoader"]
    SUP["ReviewSupervisor<br/>cluster singleton"]
    SES["SessionActor<br/>one per packet, stops itself<br/>retrieve → review → judge → approve"]
    RET["RetrieverActor<br/>vector search + named graph queries"]
    REV["ReviewerActor<br/>LLM tool loop, rules as tools"]
    JDG["JudgeActor<br/>code pre-check, then LLM verdict"]
    APR["ApprovalActor<br/>remind · escalate · outbox"]
    TRJ["TrajectoryLogger<br/>append-only"]
    PG[("PostgreSQL<br/>accounts · packets · findings · audit")]
    NEO[("Neo4j 5<br/>knowledge · graph · vectors")]
    LLM["LlmClient<br/>Anthropic · OpenAI-compatible"]

    UI -->|HTTP| WEB
    WEB -->|submit, status| SUP
    CLI -->|submit, eval| SUP
    REG -->|plugins| SUP
    SUP -->|spawn| SES
    SES -->|ask| RET
    SES -->|ask| REV
    SES -->|ask| JDG
    JDG -.->|rejected, ≤ 2 rounds| REV
    SES -->|actions| APR
    WEB -->|approve / reject| APR
    SES -.->|tell| TRJ
    RET --> NEO
    REV --> LLM
    JDG --> LLM
    TRJ --> PG
    SES --> PG
    WEB --> PG

    classDef main stroke-width:3px
    classDef ext stroke-dasharray:4 3
    class SES main
    class PG,NEO,LLM ext
```

Every external call (model, Neo4j, database) returns a `CompletionStage` that is piped back to the actor, so no actor
blocks. Files, models, email and encryption each sit behind one adapter (`FileStore`, `LlmClient`, `Notifier`,
`EncryptionService`), which keeps the move to a hosted deployment a matter of configuration.

<details>
<summary><b>Akka Typed concepts and where they live</b></summary>

| Concept | Where in EnrollCheck |
| --- | --- |
| Typed behaviors, explicit protocols | Every actor; one sealed interface of records per protocol |
| Behavior switching | `SessionActor` returns a new behavior per phase |
| Per-session child actor | One `SessionActor` per packet, stopped when its report is stored |
| Ask from outside an actor | `ReviewService` (web) and `ReviewCommand` / `EvalCommand` (CLI) with `AskPattern` |
| Request-response with ask, timeouts | `SessionActor` asks `RetrieverActor`, `ReviewerActor`, `JudgeActor`; a timeout becomes an ERROR event |
| Adapted response | Approval decisions reach the session through a message adapter |
| Generic response wrapper | Workers answer with `StatusReply` |
| Fire-and-forget | Every actor tells `TrajectoryLogger` |
| `pipeToSelf` | LLM, Neo4j and database calls in the workers |
| Timers | `ApprovalActor` reminders and escalation; `PolicyIndexer` and `OffboardingActor` background jobs |
| Supervision | Workers restart with backoff after client failures |
| Cluster | Single-node cluster with the supervisor as a cluster singleton (`ReviewSystem`) |

</details>

## Organizations and isolation

```mermaid
flowchart LR
    subgraph A["Organization A"]
        UA["Staff of A"]
    end
    subgraph B["Organization B"]
        UB["Staff of B"]
    end
    UA & UB --> S["Session<br/>orgId comes from here, never from the request"]
    S --> DAL["One org-scoped data-access layer"]
    DAL --> PA[("A's packets, findings,<br/>audit log, outbox")]
    DAL --> PB[("B's packets, findings,<br/>audit log, outbox")]
    S --> K["Retrieval"]
    K --> SH["Shared regulations<br/>per plugin, read-only"]
    K --> KA["A's own policies"]
    K --> KB["B's own policies"]
```

- Every organization-owned row carries `orgId`, and every read and write goes through one org-scoped layer.
- Shared regulations are stored **once per plugin**, never copied per organization, and only platform admins ingest them.
- An organization may **add or tighten** requirements, each citing its own policy. Loosening a plugin requirement is
  refused when saved.
- An automated isolation suite calls every endpoint as one organization and checks that the other's data never appears.

## Write a plugin

<p align="center">
  <img src="docs/assets/readme/plugins.svg" alt="Three plugin cartridges, Domain A, Domain B and Your domain, plug into the EnrollCheck core through ServiceLoader and enrollcheck-plugin-api. Each plugin brings requirements.yaml, review rules, a regulation corpus and approval actions." width="100%" />
</p>

A domain is **one JAR** that implements `EnrollCheckPlugin` from the thin `enrollcheck-plugin-api` module. The core
finds it with Java's `ServiceLoader` and never imports plugin code; one installed plugin serves every organization that
enables it.

```java
public interface EnrollCheckPlugin {
    String id();                                 // matches the packet manifest's pluginId
    RequirementSet requirements();               // parsed from requirements.yaml
    List<ReviewRule> rules();                    // checks beyond the core's standard ones
    Corpus corpus();                             // shared regulation passages with section labels
    Set<ActionType> actionsRequiringApproval();  // each with a draft template
    default BusinessCalendar calendar() { return BusinessCalendar.usFederal(); }
}
```

Most of a plugin is data. `requirements.yaml` uses one domain-free schema; the web app builds its upload form from
`applicantFields`, and the standard checks run straight from `checks`:

```yaml
plugin: my-domain
displayName: My domain
applicantFields:
  - { id: applicantName, label: Applicant name, type: text, required: true }
  - { id: startDate, label: Start date, type: date, required: true }
documentTypes:
  - id: signed-agreement
    label: Signed agreement
    fields: [applicantName, signedDate, applicantSignature]
requirements:
  - id: MD-01
    description: Agreement signed by the applicant within 3 business days of the start date
    documentType: signed-agreement
    appliesWhen: always
    checks:
      - presence
      - signature: { field: applicantSignature }
      - deadline: { field: signedDate, within: 3, unit: businessDays, after: startDate }
    citations: [ my-regulation#section-2 ]
```

| A plugin brings | Form |
| --- | --- |
| Requirements, applicant fields, document types, checks, citations | `requirements.yaml` |
| Logic the standard checks cannot express | `ReviewRule` classes, each with a passing and a failing test |
| Shared regulation passages, one section label each | Markdown or text corpus |
| What needs sign-off and what the draft says | Action types and email templates |
| Graph structure beyond what the core derives | Optional Neo4j seed |
| Labeled packets for evaluation | Synthetic packets with `expected.json` |

**The contract, enforced in CI:** plugins depend only on `enrollcheck-plugin-api` (plus `enrollcheck-plugin-testkit`
in tests), checked by ArchUnit; every plugin asset lives inside the plugin module; versions come from
`enrollcheck-bom`; and a deny-list test fails the build if domain words leak into the core or the frontend. Adding a
domain needs no core, web or frontend change. The reference plugins currently in `plugin-*/` are kept extractable this
way and will move to their own repositories.

## Evaluation

The `eval` command runs three configurations over a plugin's labeled, synthetic test set, in a dedicated evaluation
organization, and records actions without executing them.

| Config | Reviewer receives | Verification | Shows |
| --- | --- | --- | --- |
| 1 · LLM only | Packet text and requirement list in the prompt; no tools | None | Baseline |
| 2 · LLM + RAG + graph | Knowledge search, graph queries and the rule runner as tools | None | What grounding adds |
| 3 · Full system | Same tools as config 2 | Code pre-check, Judge, revision loop | What verification adds |

It reports **precision, recall, unsupported-claim rate** (a claim is supported when its citation resolves and its
quote appears on the cited page) and **time and tokens per packet**, as `results.csv` plus a `summary.md`. Runs are
kept in [`eval/results/`](eval/results/). One snapshot, a reference plugin on 20 test packets with Claude
(2026-12-03, [summary](eval/results/daycare-ma-claude-20261203-004200/summary.md)):

| Config | Precision | Recall | Unsupported rate | Mean time | Unverified (sent to a person) |
| --- | ---: | ---: | ---: | ---: | ---: |
| 1 · LLM only | 0.93 | 0.78 | 0.00 | 5.2 s | n/a |
| 2 · LLM + RAG + graph | 0.84 | 0.89 | 0.00 | 16.5 s | n/a |
| 3 · Full system | 0.88 | 0.78 | 0.00 | 20.1 s | 3 |

<sub>Model outputs are not deterministic; small test sets move a lot between runs. The same audit found 0 executed
actions without an approval in all 60 trajectories.</sub>

## Quickstart

**Requirements:** Java 21+, Maven, Docker (PostgreSQL and Neo4j), Node 22+ for the frontend.

**1 · Just look at the UI**, on synthetic mock data, no backend:

```sh
cd frontend && npm ci && npm run dev      # http://127.0.0.1:5173  (?as=org-admin to switch role)
```

**2 · Review a packet from the CLI**, offline, no API key, no database:

```sh
mvn -q -DskipTests -Dskip.npm package -pl enrollcheck-cli -am
echo approve | java -jar enrollcheck-cli/target/enrollcheck.jar review \
  plugin-stub/samples/missing-address --llm fake --out /tmp/enrollcheck-out
```

It prints the findings, asks you to approve the proposed reminder, and writes `report.json`, the trajectory and a
static report page under `--out`.

**3 · Run the full web app.** Put the settings listed in [docs/running.md](docs/running.md) into a git-ignored `.env`
(no value ships in the repo), then:

```sh
set -a; source .env; set +a
docker compose up -d                                   # PostgreSQL and Neo4j
mvn -q -DskipTests package                             # also builds the frontend into the jar
java -jar enrollcheck-web/target/enrollcheck-web.jar   # http://127.0.0.1:8080, offline model by default
```

With `ENROLLCHECK_SEED_PASSWORD` set, the local profile seeds a demo organization to sign in with. To use a real model,
start with `--enrollcheck.web.llm=claude` and set `ANTHROPIC_API_KEY` and `ENROLLCHECK_LLM_MODEL`; no model is pinned.
Docker image, profiles, health checks, the REST API and model connections: [docs/running.md](docs/running.md).

**Tests:** `mvn -q test` runs the unit tests on a fake LLM. `mvn -q verify -Pintegration` adds the Neo4j and real-API
tests (needs Docker; the API tests skip without a key). CI runs both on every push, with no secrets.

## Repository layout

| Module | What it holds |
| --- | --- |
| [`enrollcheck-plugin-api`](enrollcheck-plugin-api) | The thin, semantically versioned contract plugins implement |
| [`enrollcheck-plugin-testkit`](enrollcheck-plugin-testkit) | Test helpers for plugin authors |
| [`enrollcheck-core`](enrollcheck-core) | Actors, review pipeline, rules engine, retrieval, LLM clients, approvals. No domain vocabulary |
| [`enrollcheck-store`](enrollcheck-store) | PostgreSQL stores and Flyway migrations; the org-scoped data-access layer |
| [`enrollcheck-web`](enrollcheck-web) | Spring web layer: sign-in, roles, REST API; serves the frontend |
| [`enrollcheck-cli`](enrollcheck-cli) | `ingest`, `review`, `eval` and `report` for platform admins and developers |
| [`frontend`](frontend) | React + TypeScript + Tailwind staff app, tokens generated from DESIGN.md |
| [`enrollcheck-bom`](enrollcheck-bom) | Versions for plugins, so they build outside this repository |
| `plugin-*` | Reference domain plugins and a minimal stub; each will move to its own repository |
| [`eval`](eval) | Evaluation results |

## Status

A CSYE7374 final project, built in five milestones ([requirements, section 17](docs/requirements.md)):

| Milestone | Scope |
| --- | --- |
| M1 · Skeleton end to end | Store, sign-in and roles, orgId everywhere, actors, LLM client, REST API, first screen |
| M2 · First domain | Requirements, rules, cited corpus, Neo4j graph, real reviewer with tools, labeled test set |
| M3 · Judge, approvals, audit | Pre-check, Judge loop, timers and escalation, outbox, audit log |
| M4 · Second domain, isolation | A second plugin with no core change, organization knowledge, isolation suite |
| M5 · Polish | Document viewer, organization requirements, model connections, offboarding, user guide, demo |

The day-by-day log, with the commands run and their output, is in [docs/PROGRESS.md](docs/PROGRESS.md).

## Documentation

| | |
| --- | --- |
| [Requirements](docs/requirements.md) | Requirements and acceptance criteria (v0.3) |
| [Decisions](docs/DECISIONS.md) | Every design choice and its status |
| [Running](docs/running.md) | Configuration, Docker, profiles, REST API, report page |
| [User guide](docs/user-guide.md) | For staff and Org admins |
| [Demo script](docs/demo.md) | The two-organization browser demo |
| [Deployment](docs/deployment.md) | The intended hosted shape (description only) |
| [Design system](DESIGN.md) | Tokens, components and copy rules for the UI |
| [Workflow](docs/WORKFLOW.md) | How each slice is planned, built and reviewed |

## License

[MIT](LICENSE). The README art is generated by [`tools/readme_art.py`](tools/readme_art.py) from DESIGN.md colors.
All people, documents and emails in screenshots and samples are synthetic.

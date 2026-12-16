> [!IMPORTANT]
> **Presenter copy of the README.** Same content as [README.md](README.md), with a 2–3 minute talk track in the green
> boxes. Read the 🎤 boxes, point at the picture under or above each one, and scroll past the ⏭ sections. Then switch
> to the live demo ([docs/demo.md](docs/demo.md)).

<p align="center">
  <img src="docs/assets/readme/banner.svg" alt="EnrollCheck hand-drawn banner: a stack of documents under a magnifying glass, with the tags missing, expired and verified. Document packet review you can check." width="100%" />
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

[Quickstart](#quickstart) · [How a review works](#how-a-review-works) · [Architecture](#architecture) · [Write a plugin](#write-a-plugin)

</div>

> [!TIP]
> **🎤 1 · What it is** · _~20 s_
>
> EnrollCheck reviews a document packet — an applicant's forms and records — against a set of
> requirements, and tells staff what is **missing, expired, late, unsigned or inconsistent**.
> It's for small organizations that check paperwork by hand today and can't afford an AI that guesses.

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

> [!TIP]
> **🎤 2 · Why you can trust it — three guarantees** · _~30 s_
>
> 1. **Every finding is cited** — it carries the quote and the regulation passage it rests on.
> 2. **Every finding is verified** — code checks the quote really exists, then a second model double-checks it.
> 3. **Nothing goes out without a human** — every email waits for a person's approval, and a timeout never approves.
>
> And every step goes to an append-only audit log. *You'll see each of these in the demo.*


<details>
<summary><kbd>Contents</kbd></summary>

- [What it is, and what it is not](#what-it-is-and-what-it-is-not)
- [Organizations and roles](#organizations-and-roles)
- [How a review works](#how-a-review-works)
- [A tour of the web app](#a-tour-of-the-web-app)
- [Architecture](#architecture)
- [Organizations and isolation](#organizations-and-isolation)
- [Storage](#storage)
- [Write a plugin](#write-a-plugin)
- [Quickstart](#quickstart)
- [Repository layout](#repository-layout)
- [License](#license)

</details>

> [!NOTE]
> ⏭ **Skip while presenting:** this table and *Organizations and roles*. Go straight to **How a review works**.

## What it is, and what it is not

| EnrollCheck is | EnrollCheck is not |
| --- | --- |
| A **multi-tenant** web app: organizations sign in, enable domains and see only their own packets, findings, audit logs and policies | A system of record. It reviews packets; it does not replace the organization's files |
| A **domain-free core** on Akka Typed, with all domain rules, regulations and templates in plugins | A legal opinion. Findings point to the regulation passage so a person can decide |
| A **human-in-the-loop** reviewer: findings are verified, actions wait for approval, timeouts never approve | An email robot. Approved drafts go to the organization's outbox; nothing is sent on its own |
| **Model-agnostic** behind one `LlmClient`: the platform default, or the organization's own Anthropic or OpenAI-compatible model | Hosted. It is a course project you run yourself; the [deployment notes](docs/deployment.md) describe the later shape |

## Organizations and roles

<p align="center">
  <img src="docs/assets/readme/roles.svg" alt="Hand-drawn org chart. The EnrollCheck platform, run by platform admins, holds many organizations. Each organization has Org admins and staff and enables the domains it needs." width="100%" />
</p>

One installation serves many **organizations**. A **platform admin** creates them, installs plugins and ingests the
shared regulations. Inside an organization, **Org admins** manage users, enabled domains, private knowledge, settings
and the model connection, and **staff** upload packets, read findings and approve drafts. Every user belongs to
exactly one organization.

## How a review works

<p align="center">
  <img src="docs/assets/readme/pipeline.svg" alt="Seven steps: packet, retrieve, review, pre-check, judge, approve, outbox. Rejected findings go back from the judge to the reviewer for at most two rounds. A person approves every outbound action. Every step is logged to an append-only trajectory." width="100%" />
</p>

> [!TIP]
> **🎤 3 · How one review runs (point at the seven boxes)** · _~30 s_
>
> Packet → retrieve the rules → the reviewer model checks, with the standard checks running **in code** →
> a code pre-check drops fabricated quotes → a judge model verifies each finding, at most two revision rounds →
> a person approves → outbox.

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

<p align="center">
  <img src="docs/assets/readme/lifecycle.svg" alt="Hand-drawn action lifecycle: proposed, pending approval, approved, executed. A person can reject. When reminders run out it escalates to the Org admin, who approves or rejects. A note says timer to approved never happens." width="100%" />
</p>

<sub>Action lifecycle. No timer ever leads to <code>approved</code>: the audit suite checks that no
<code>ACTION_EXECUTED</code> event exists without an earlier approval by a user of that organization.</sub>

> [!NOTE]
> ⏭ **Skip while presenting:** the lifecycle picture above and this tour — the live demo shows every screen.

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

<p align="center">
  <img src="docs/assets/readme/architecture.svg" alt="Hand-drawn actor diagram. The web app and CLI submit work through the web layer and the supervisor, which spawns one SessionActor per packet. The session asks the Retriever, Reviewer and Judge, sends actions to the ApprovalActor and tells the TrajectoryLogger every step. Stores: Neo4j, the LLM client, PostgreSQL and the outbox." width="100%" />
</p>

> [!TIP]
> **🎤 4 · Architecture (point at the actor diagram)** · _~30 s_
>
> Built on **Akka Typed**: a supervisor spawns **one SessionActor per packet**, which asks three workers —
> Retriever, Reviewer, Judge. No actor blocks; every external call is piped back to the actor.
> Models sit behind one `LlmClient` interface, so it's **model-agnostic**: the platform default,
> or an organization's own Anthropic or OpenAI-compatible model.

> [!NOTE]
> ⏭ **Skip while presenting:** the Akka concepts table below (open it only if asked).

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

<p align="center">
  <img src="docs/assets/readme/isolation.svg" alt="Two organizations, A and B. Their requests pass through the sign-in session, which supplies the orgId, and one org-scoped data layer, into separate stores. A request from B toward A's data is stopped at a wall. Both read the same shared regulations, stored once per plugin and read-only." width="100%" />
</p>

> [!TIP]
> **🎤 5a · Many organizations (point at the wall)** · _~20 s_
>
> It's **multi-tenant**: each organization sees only its own data — every row carries an orgId,
> and an isolation test suite calls every endpoint to prove it.

- Every organization-owned row carries `orgId`, and every read and write goes through one org-scoped layer.
- Shared regulations are stored **once per plugin**, never copied per organization, and only platform admins ingest them.
- An organization may **add or tighten** requirements, each citing its own policy. Loosening a plugin requirement is
  refused when saved.
- An automated isolation suite calls every endpoint as one organization and checks that the other's data never appears.

> [!NOTE]
> ⏭ **Skip while presenting:** *Storage*. Scroll to the plugin picture in **Write a plugin**.

## Storage

<p align="center">
  <img src="docs/assets/readme/storage.svg" alt="Hand-drawn storage diagram. The app reaches three stores only through three doors: one org-scoped data layer to PostgreSQL, named parameterized queries to Neo4j, and the FileStore interface to file storage. PostgreSQL holds accounts, packets, findings, approvals and an insert-only audit log. Neo4j holds knowledge chunks with a vector index and the requirement graph. File storage holds uploads in a folder per organization. orgId partitions every store." width="100%" />
</p>

Three stores, each for what it does best, and each reached through exactly one door. **PostgreSQL** is the record of
truth; the app's database role cannot update or delete audit events. **Neo4j** holds the knowledge chunks with their
vector index and the requirement graph; the model only calls named queries and never writes Cypher. **File storage**
keeps uploads and policy files in a folder per organization, and the database stores only their paths. Swapping the
local folder for S3, or a model provider for another, is one adapter and some configuration.

## Write a plugin

<p align="center">
  <img src="docs/assets/readme/plugins.svg" alt="Hand-drawn plugin pieces, domain A, domain B and your domain, above the EnrollCheck core. Your domain slides into its socket. Each plugin brings requirements.yaml, review rules, a regulation corpus and approval actions." width="100%" />
</p>

> [!TIP]
> **🎤 5b · Domains are plugins — then switch to the demo** · _~20 s_
>
> The core knows **nothing about any domain**: childcare and employee onboarding are both plugins.
> Adding a domain needs **no frontend change** — same screens, different domain. I'll show that in the demo.
>
> **Let me show you — two organizations, one childcare packet, one onboarding packet.** → open the app

> [!NOTE]
> ⏭ **Skip while presenting:** everything below (plugin details, Quickstart, Repository layout, License).


A domain is **one JAR** that implements `EnrollCheckPlugin` from the thin `enrollcheck-plugin-api` module. The core
finds it with Java's `ServiceLoader` and never imports plugin code; one installed plugin serves every organization that
enables it.

Most of a plugin is data: a `requirements.yaml` in one domain-free schema declares the upload form's fields, the
document types, each requirement with the condition it applies under, its checks and its citations. The standard
checks run straight from it; only logic they cannot express needs a Java rule.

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

## License

[MIT](LICENSE). The README illustrations are generated by [`tools/readme_art.py`](tools/readme_art.py); their handwriting
font is Kalam ([SIL OFL 1.1](docs/assets/readme/fonts/OFL.txt)).
All people, documents and emails in screenshots and samples are synthetic.

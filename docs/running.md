# Running EnrollCheck

Reference for running the web app, the Docker image and the static report page. The short version is in the
[README quickstart](../README.md#quickstart). This page holds the full detail that used to live in the README.

## Web app (staff)

Put these in the git-ignored `.env` (choose your own values; none ships in the repo):

```sh
POSTGRES_URL=jdbc:postgresql://127.0.0.1:5432/enrollcheck
POSTGRES_USER=enrollcheck_app            # the app's role
POSTGRES_PASSWORD=...
POSTGRES_MIGRATION_USER=enrollcheck_owner  # owns the schema, runs the Flyway migrations
POSTGRES_MIGRATION_PASSWORD=...
NEO4J_PASSWORD=...
ENROLLCHECK_ADMIN_EMAIL=you@example.org  # the first platform admin, created at first start (AC-02)
ENROLLCHECK_ADMIN_PASSWORD=...           # at least 12 characters
ENROLLCHECK_SEED_PASSWORD=...            # optional: seeds a demo organization (local profile only)
ENROLLCHECK_ENCRYPTION_KEY=...           # 32 bytes, base64 (openssl rand -base64 32); required in prod (DR-09)
ENROLLCHECK_SIGN_IN_KEY=...              # key of the sign-in attempts' pseudonyms (openssl rand -hex 32); required in prod (DR-14)
```

```sh
set -a; source .env; set +a
docker compose up -d                                         # PostgreSQL and Neo4j
mvn -q -DskipTests package
java -jar enrollcheck-web/target/enrollcheck-web.jar          # http://127.0.0.1:8080, local profile, offline LLM
```

Or run the app in Docker too (DR-05), built from this checkout:

```sh
set -a; source .env; set +a
docker compose --profile app up -d --build                   # PostgreSQL plus the app on http://127.0.0.1:8080
```

The image runs as a non-root user and defaults to the prod profile; compose starts it with `local` and the offline
LLM unless `SPRING_PROFILES_ACTIVE` / `ENROLLCHECK_WEB_LLM` say otherwise. Health: `/actuator/health/liveness` and
`/actuator/health/readiness` (PostgreSQL, and Neo4j when `NEO4J_URI` is set; DR-04). Logs are JSON on stdout in prod,
with `requestId` and `orgId` (DR-07). Writes need the `X-XSRF-TOKEN` header echoing the `XSRF-TOKEN` cookie
(sign-in and sign-out excepted). Uploads are checked by content, and originals download as attachments (DR-13).

The local profile migrates the database at start and, with `ENROLLCHECK_SEED_PASSWORD`, creates "Demo organization"
with `orgadmin@example.org` (Org admin) and `staff@example.org` (Staff), both with that password. Sign in with an
email and password. Profiles: `local` (default), `test` (unit tests: in-memory stores), `prod` (every setting from
the environment; it refuses to start when one is missing, DR-01). Sign-in API: `POST /api/auth/login`
`{email, password}`, `POST /api/auth/logout`, `GET /api/me`. Admin API: `/api/admin/users` and
`/api/admin/plugins` (Org admins), `/api/platform/organizations` (platform admins). Every packet, audit log, approval
and outbox entry belongs to one organization, and users see only their own (the isolation suite checks every endpoint).

It listens on localhost only and keeps packets, reports and audit logs in the git-ignored `data/` folder (organizations, users, sign-in sessions, packets, reports, the audit log and the outbox are in PostgreSQL; uploaded
files are under `data/<orgId>/`). With
`--enrollcheck.web.llm=claude` it uses the platform default model. No model is pinned (D18): put
`ANTHROPIC_API_KEY` and `ENROLLCHECK_LLM_MODEL` (the model id) in `.env` and load it first
(`set -a; source .env; set +a`). Other model settings (`ENROLLCHECK_LLM_PROVIDER`, `_EFFORT`, `_ACCEPTED_SAMPLING`,
`ENROLLCHECK_JUDGE_MODEL`, ...) and the data folder (`ENROLLCHECK_DATA_DIR`) are listed in [DECISIONS.md](DECISIONS.md).
The REST API (SPEC section 4) so far: `GET /api/plugins`, `POST /api/packets` (multipart: `pluginId`,
`applicant` and `documentTypes` as JSON, `files`), `GET /api/packets`, `GET /api/packets/{id}`, and for the document
viewer `GET /api/packets/{id}/documents/{docId}/pages` (page text, evidence highlights, sensitive ranges) and
`GET /api/packets/{id}/documents/{docId}` (the original file; opening it is logged), and for the citation side panel
`GET /api/plugins/{pluginId}/passages/{chunkId}` (`#` sent as `%23`).

When `frontend/` is present, `mvn package` also builds the staff frontend (Node is downloaded into `target/`) and
the jar serves it at http://127.0.0.1:8080. `-Dskip.npm` skips that step.

Model connections (LM-03..LM-09): an Org admin can connect the organization's own model per role (Reviewer,
Judge) at `GET/PUT/DELETE /api/admin/model-connections[/{role}]` and `POST /api/admin/model-connections/test`;
otherwise the platform default applies. Providers: Anthropic, or any OpenAI-compatible chat-completions server with
tool calling. A connection is saved only after the server's test passes (one tool call with schema-valid input). Base
URLs must be HTTPS; private-network hosts need the platform admin's approval in `ENROLLCHECK_PRIVATE_MODEL_HOSTS`
(comma-separated host names). Keys are stored encrypted (`ENROLLCHECK_ENCRYPTION_KEY`) and never returned. The test
waits at most `ENROLLCHECK_WEB_CONNECTION_TEST_TIMEOUT` (default 30s) per call.

Demo script (two organizations): [demo.md](demo.md). User guide for staff and Org admins:
[user-guide.md](user-guide.md).

## Report page

Every `review` writes a static, read-only report page next to its report.json:
`<output-dir>/report-html/<sessionId>.html`. It shows the issues with their citations, the document requests and the audit log, and it opens offline (fonts, icons and script are embedded). It is a developer and CLI artifact (D6): staff use the web app.

To write pages for existing reports, such as an eval run's:

```sh
java -jar enrollcheck-cli/target/enrollcheck.jar report eval/results/<run>/predictions/reports --out /tmp/pages
```

The page follows DESIGN.md pattern j. Evidence quotes and raw payloads are hidden until shown, one item at a time.
Bundled third-party files: Inter and JetBrains Mono (SIL OFL 1.1, Latin subsets from @fontsource 5.3.0) and Lucide icons (ISC, lucide-static 1.70.0); their licenses are in `enrollcheck-cli/src/main/resources/report/`.

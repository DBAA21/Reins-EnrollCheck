# Reins-EnrollCheck
CSYE7374 Final Project

## Web app (staff)

```sh
mvn -q -DskipTests package
java -jar enrollcheck-web/target/enrollcheck-web.jar          # http://127.0.0.1:8080, offline LLM
```

It listens on localhost only and keeps packets, reports and audit logs in the git-ignored `data/` folder. With
`--enrollcheck.web.llm=claude` it uses the platform default model. No model is pinned (D18): put
`ANTHROPIC_API_KEY` and `ENROLLCHECK_LLM_MODEL` (the model id) in `.env` and load it first
(`set -a; source .env; set +a`). Other model settings (`ENROLLCHECK_LLM_PROVIDER`, `_EFFORT`, `_ACCEPTED_SAMPLING`,
`ENROLLCHECK_JUDGE_MODEL`, ...) and the data folder (`ENROLLCHECK_DATA_DIR`) are listed in docs/DECISIONS.md.
The REST API (SPEC section 4) so far: `GET /api/plugins`, `POST /api/packets` (multipart: `pluginId`,
`applicant` and `documentTypes` as JSON, `files`), `GET /api/packets`, `GET /api/packets/{id}`, and for the document
viewer `GET /api/packets/{id}/documents/{docId}/pages` (page text, evidence highlights, sensitive ranges) and
`GET /api/packets/{id}/documents/{docId}` (the original file; opening it is logged), and for the citation side panel
`GET /api/plugins/{pluginId}/passages/{chunkId}` (`#` sent as `%23`).

When `frontend/` is present, `mvn package` also builds the staff frontend (Node is downloaded into `target/`) and
the jar serves it at http://127.0.0.1:8080. `-Dskip.npm` skips that step.

Demo script: [docs/demo.md](docs/demo.md). Staff guide: [docs/staff-guide.md](docs/staff-guide.md).

## Report page

Every `review` writes a static, read-only report page next to its report.json:
`<output-dir>/report-html/<sessionId>.html`. It shows the issues with their citations, the document requests and the audit log, and it opens offline (fonts, icons and script are embedded). It is a developer and CLI artifact (D6): staff use the web app.

To write pages for existing reports, such as an eval run's:

```sh
java -jar enrollcheck-cli/target/enrollcheck.jar report eval/results/<run>/predictions/reports --out /tmp/pages
```

The page follows DESIGN.md pattern j. Evidence quotes and raw payloads are hidden until shown, one item at a time.
Bundled third-party files: Inter and JetBrains Mono (SIL OFL 1.1, Latin subsets from @fontsource 5.3.0) and Lucide icons (ISC, lucide-static 1.70.0); their licenses are in `enrollcheck-cli/src/main/resources/report/`.

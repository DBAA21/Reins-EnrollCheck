# EnrollCheck staff web app

React + TypeScript + Vite + Tailwind v4 + shadcn/ui (SPEC section 4, D13). It runs either on synthetic mock data (`src/mocks/`; every person, document and email in it is made up) or on the `enrollcheck-web` REST API.

## Run

Requires Node 22 or later.

```sh
cd frontend
npm ci
npm run dev          # mock data: http://127.0.0.1:5173 (the /design route shows every token and component)
```

In mock mode, `?as=staff`, `?as=org-admin`, `?as=platform-admin` or `?as=signed-out` picks who is signed in (DESIGN.md pattern k); the choice sticks for the browser tab. Staff is the default. Demo changes (a checklist turned off, a new packet, a decision) are saved in the browser's localStorage, so they survive a reload and show up in other tabs; `?demo=reset` starts again from the fixtures. Uploaded files are kept only until the page reloads.

Against the real API (offline LLM unless the web app is started with `--enrollcheck.web.llm=claude`):

```sh
mvn -q -DskipTests package                              # from the repo root
java -jar enrollcheck-web/target/enrollcheck-web.jar    # http://127.0.0.1:8080
cd frontend && npm run dev:api                          # http://127.0.0.1:5173, /api proxied to :8080
```

Sign-in uses the v0.3 endpoints (`POST /api/auth/login` with email and password), so it needs a server with requirements v0.3 M1; the v0.2 server only has `/api/login`. The proxy keeps the browser's Host header, so the web app's origin check treats the dev server's requests as same-origin. The regulation passage endpoint (`getPassage`) comes with enrollcheck-web PR #17; on an older server the citation panel shows its error state.

## Checks (the same steps the CI `frontend` job runs)

```sh
npm run design:lint  # lint ../DESIGN.md with @google/design.md@0.4.0
npm run design:check # fail if src/styles/theme.css is out of date with DESIGN.md
npm run check:domain # no domain words outside src/mocks/fixtures (UI-11)
npm run build        # typecheck + production build into dist/
npm run test:a11y    # axe (WCAG 2.1 A/AA) on every page, in the system Chrome
```

## Design tokens

`src/styles/theme.css` is **generated**. Never edit it by hand. After changing DESIGN.md, run `npm run design:sync`. The script runs `@google/design.md@0.4.0 export --format css-tailwind`, adds the line heights and weights that the export leaves out, and resets Tailwind's default palette, type scale and radii, so only DESIGN.md tokens can be used. `src/styles/index.css` maps shadcn/ui's CSS variables onto those tokens.

## Layout

- `src/api/`: domain-free types, the `ApiClient` interface (each method names its REST endpoint) and `HttpApiClient`.
- `src/mocks/`: `MockApiClient`, plus `fixtures/`, which stands in for plugin content and is the only place with domain words.
- `src/components/ui/`: shadcn/ui primitives (added with `shadcn@4.23.0`), restyled to DESIGN.md tokens.
- `src/components/`: EnrollCheck components (StatusTag, FindingRow, CitationPanel, ApprovalCard, AuditTimeline, PluginBadge, MaskedValue, FileDropzone, states).
- `src/pages/`: Packets, New packet, Packet review, Approvals, Audit log, Design.

# EnrollCheck staff web app

React + TypeScript + Vite + Tailwind v4 + shadcn/ui (SPEC section 4, D13). Until the `enrollcheck-web` REST API exists, the app runs on synthetic mock data (`src/mocks/`). Every person, document and email in it is made up.

## Run

Requires Node 22 or later.

```sh
cd frontend
npm ci
npm run dev          # http://127.0.0.1:5173 (the /design route shows every token and component)
```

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

- `src/api/`: domain-free types and the `ApiClient` interface. Each method names its REST endpoint.
- `src/mocks/`: `MockApiClient`, plus `fixtures/`, which stands in for plugin content and is the only place with domain words.
- `src/components/ui/`: shadcn/ui primitives (added with `shadcn@4.23.0`), restyled to DESIGN.md tokens.
- `src/components/`: EnrollCheck components (StatusTag, FindingRow, CitationPanel, ApprovalCard, AuditTimeline, PluginBadge, MaskedValue, FileDropzone, states).
- `src/pages/`: Packets, New packet, Packet review, Approvals, Audit log, Design.

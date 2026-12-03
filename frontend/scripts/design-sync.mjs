#!/usr/bin/env node
// Regenerates src/styles/theme.css from ../DESIGN.md (CLAUDE.md "UI and design": DESIGN.md is the single source
// of truth). Usage: `npm run design:sync` writes the file; `npm run design:check` fails if it is out of date.
//
// theme.css = Tailwind defaults reset + the pinned `@google/design.md export --format css-tailwind` output +
// line heights and weights read from DESIGN.md's typography tokens (the export leaves them off text-* utilities). Never edit it by hand.
import { execFileSync } from "node:child_process";
import { readFileSync, writeFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const DESIGN_MD_VERSION = "0.4.0"; // keep in step with docs/design/reference/README.md
const here = dirname(fileURLToPath(import.meta.url));
const designPath = resolve(here, "../../DESIGN.md");
const outPath = resolve(here, "../src/styles/theme.css");
const check = process.argv.includes("--check");

const npx = process.platform === "win32" ? "npx.cmd" : "npx";
const exported = execFileSync(
  npx,
  ["-y", `@google/design.md@${DESIGN_MD_VERSION}`, "export", "--format", "css-tailwind", designPath],
  { encoding: "utf8" },
).trim();

/** [token, property, value] for lineHeight and fontWeight, from the YAML front matter (two-space indented maps). */
function typeExtras(markdown) {
  const front = markdown.split(/\n---\n/, 1)[0];
  const block = front.split(/\ntypography:\n/)[1]?.split(/\n[a-z]/)[0] ?? "";
  const out = [];
  let token = null;
  for (const line of block.split("\n")) {
    const name = line.match(/^ {2}([a-z0-9-]+):\s*$/);
    if (name) token = name[1];
    const lh = line.match(/^ {4}lineHeight:\s*([0-9.]+)\s*$/);
    if (token && lh) out.push([token, "line-height", lh[1]]);
    const fw = line.match(/^ {4}fontWeight:\s*([0-9]+)\s*$/);
    if (token && fw) out.push([token, "font-weight", fw[1]]);
  }
  if (!out.some(([, prop]) => prop === "line-height")) throw new Error("No typography lineHeight found in DESIGN.md");
  return out;
}

const lh = typeExtras(readFileSync(designPath, "utf8"))
  .map(([name, prop, value]) => `  --text-${name}--${prop}: ${value};`)
  .join("\n");

const generated = `/* GENERATED FILE. Do not edit by hand.
   Source: ../../../DESIGN.md, via \`npm run design:sync\` (@google/design.md@${DESIGN_MD_VERSION} export --format css-tailwind).
   CI fails when this file is out of date (\`npm run design:check\`). */

/* Only DESIGN.md tokens: drop Tailwind's default palette, type scale, radii and shadows. */
@theme {
  --color-*: initial;
  --text-*: initial;
  --radius-*: initial;
  --shadow-*: initial;
}

${exported}

/* Line heights and weights from DESIGN.md typography tokens, so text-<token> sets all three (not part of the export). */
@theme {
${lh}
}
`;

if (check) {
  let current = "";
  try {
    current = readFileSync(outPath, "utf8");
  } catch {
    // missing counts as out of date
  }
  if (current !== generated) {
    console.error("src/styles/theme.css is out of date with DESIGN.md. Run `npm run design:sync` and commit the result.");
    process.exit(1);
  }
  console.log("theme.css is up to date with DESIGN.md.");
} else {
  writeFileSync(outPath, generated);
  console.log(`Wrote ${outPath}`);
}

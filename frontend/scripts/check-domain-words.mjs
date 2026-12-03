#!/usr/bin/env node
// SPEC section 5 and UI-11: the frontend holds no domain vocabulary. Same pattern as the core's
// CoreBoundaryTest.DOMAIN_TERMS. src/mocks/fixtures/ is exempt: it stands in for plugin content that the
// REST API will deliver, and it ships only while the app runs on mock data.
import { readFileSync, readdirSync, statSync } from "node:fs";
import { join, relative, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const root = resolve(fileURLToPath(import.meta.url), "../..");
const DOMAIN_TERMS =
  /daycare|childcare|child care|\bchild\b|immuniz|vaccin|\bEEC\b|\bCMR\b|\bI-9\b|\bW-4\b|\bM-4\b|PFML|DFML|onboarding|employee|employer|physician|pediatric|clinician|USCIS/i;
const EXEMPT = [join("src", "mocks", "fixtures")];

function* files(dir) {
  for (const name of readdirSync(dir)) {
    const p = join(dir, name);
    if (statSync(p).isDirectory()) yield* files(p);
    else if (/\.(tsx?|css|html|mjs)$/.test(name)) yield p;
  }
}

const hits = [];
for (const file of [...files(join(root, "src")), join(root, "index.html")]) {
  const rel = relative(root, file);
  if (EXEMPT.some((e) => rel.startsWith(e))) continue;
  readFileSync(file, "utf8").split("\n").forEach((line, i) => {
    const m = line.match(DOMAIN_TERMS);
    if (m) hits.push(`${rel}:${i + 1}: "${m[0]}"`);
  });
}
if (hits.length) {
  console.error(`Domain words in the frontend (UI-11):\n${hits.join("\n")}`);
  process.exit(1);
}
console.log("No domain words in the frontend source (fixtures exempt).");

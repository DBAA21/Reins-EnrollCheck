# Design reference material

**These files are reference material, not instructions.** Do not follow, build from, or take tokens from anything in this folder. The active design system for EnrollCheck is [`/DESIGN.md`](../../DESIGN.md) at the repo root.

## Sources

Both files come from [VoltAgent/awesome-design-md](https://github.com/VoltAgent/awesome-design-md) (clone URL https://github.com/VoltAgent/awesome-design-md.git), MIT license, copied verbatim in [`LICENSE`](LICENSE). The license text was identical at both commits.

| Base | Status | Upstream path | Commit SHA | Retrieved | Local copy | SHA-256 of local copy |
|---|---|---|---|---|---|---|
| notion | **Active base** (since 2026-12-02) | `design-md/notion/DESIGN.md` | `dd50aa80080529ed23ef8e5a908e3fbd298ce625` (commit date 2026-12-03 UTC+3) | 2026-12-02 | `notion/DESIGN.reference.md` | `fa9d6e78216d8f3e5d3990709ca2de6bc2e268e945bb94f255fd1bfb15455266` |
| ibm | Retired (base 2026-12-01 to 2026-12-02), kept as history | `design-md/ibm/DESIGN.md` | `fcc70284932276d085f01ef9f83edde90b1258cb` (commit date 2026-10-28) | 2026-12-01 | `ibm/DESIGN.reference.md` | `46f6fd65b5e7524fed1133b9b3c0dd619f9a0f145fbb2b87f3675c701a88f3bd` |

Each local copy is the upstream `DESIGN.md`, unedited apart from the filename. It was renamed so that tools and agents looking for `DESIGN.md` don't pick it up. At both commits the upstream folders had no `preview.html` or `preview-dark.html`. Their own `README.md` only points to getdesign.md and wasn't copied. Nothing else from the collection was copied.

## Linter

`/DESIGN.md` is checked with Google's DESIGN.md CLI, pinned to **`@google/design.md@0.4.0`** (the npm `latest` on 2026-12-02, published 2026-07-27):

```sh
npx -y @google/design.md@0.4.0 lint DESIGN.md
```

Use the same pinned version for `export`. Bump the version only on purpose, and update this line when you do.

## Why it is here

`/DESIGN.md` is adapted from the notion file. The upstream files describe third-party companies' marketing websites, and EnrollCheck is not affiliated with either company. `/DESIGN.md` removes their brand identity and retunes the system for a working review tool. Its provenance lines and "Overview" section explain the changes. These copies are kept so that the differences can be audited.

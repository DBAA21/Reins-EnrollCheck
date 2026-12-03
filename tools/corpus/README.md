# Regulation corpus tools

The daycare-ma plugin's corpus (`plugin-daycare-ma/src/main/resources/daycare-ma/corpus/*.md`) is the
verbatim text of Massachusetts EEC regulations, one Markdown file per regulation and one `## <section
label>` passage per section intro and numbered subsection. Each passage becomes a regulation chunk
(SPEC section 6, KR-01) and is ingested into the Neo4j vector index by `enrollcheck ingest`.

mass.gov refuses automated downloads, so the owner downloads the official PDFs by hand. Since
2026-12-03 the originals are kept in `sources/daycare-ma/`, with their checksums in `sources/README.md`.
The Westlaw export of 606 CMR 14.00 is not committed (the repository is public); copy it into
`sources/daycare-ma/` before a rebuild.

## Rebuild

```bash
tools/corpus/build-daycare.sh sources/daycare-ma /tmp/corpus-work
```

Steps per file:
1. `Extract.java` uses Apache PDFBox (already a project dependency) to write the text of each page.
2. `regs_to_md.py` removes running headers and footers, page numbers, the table of contents and "continued"
   markers, rejoins wrapped lines, and starts a passage at each section and numbered subsection.
3. `verify_md.py` checks the result word by word against the page text. The output must add no word, and
   every word it removes must come from a line the converter reported as removed. Expect `added 0` and
   `unexplained 0` for every file.

Files used (downloaded 2026-12-01):

| Markdown | Source PDF |
|---|---|
| eec-606-cmr-7.md | family-group-school-age-child-care-programs-606-cmr-7.pdf |
| eec-606-cmr-3.md | 2026.04.30 Residential programs serving children and teen parents (606 CMR 3).pdf |
| eec-606-cmr-5.md | 606 CMR 5.00 Adoption & Placement Regs Effective Mar 9 2018.pdf |
| eec-606-cmr-10.md | 606 CMR 10 Child Care Financial Assistance 1-1-26.pdf |
| eec-606-cmr-14.md | Chapter 14.00 Criminal Offender and Other Background Record Checks.pdf |
| eec-606-cmr-15.md | 606cmr15.pdf |
| occs-102-cmr-1.md | 102cmr1.pdf |

Not used: `residential-regulations-amend.docx`. It is an older version of 606 CMR 3.00, and two versions
of one regulation would give conflicting passages.

Only 606 CMR 7.00 is cited by daycare-ma's requirements. The other regulations are in the corpus so that
retrieval has realistic neighbors to tell apart.

## onboarding-ma

```bash
tools/corpus/build-onboarding.sh sources/onboarding-ma /tmp/onboarding-work
```

The onboarding corpus is verbatim excerpts, not full text (DECISIONS): `onboarding-passages.json` lists each passage
by its source, section label, first phrase and last phrase. `build_onboarding.py` takes the source text between
them after dropping page markers, running headers, bullet glyphs, link targets and the listed mid-sentence column
headings of the printed web pages; it adds no word and prints what it dropped. A rebuild from the committed
sources gives the committed corpus unchanged.

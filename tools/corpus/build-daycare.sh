#!/usr/bin/env bash
# Rebuilds the daycare-ma regulation corpus from the official PDFs (see README.md).
# usage: tools/corpus/build-daycare.sh <folder with the PDFs> <work folder>
set -euo pipefail
PDFS="$1"; WORK="$2"
HERE="$(cd "$(dirname "$0")" && pwd)"
OUT="$HERE/../../plugin-daycare-ma/src/main/resources/daycare-ma/corpus"
M2="${M2_REPO:-$HOME/.m2/repository}"
CP="$M2/org/apache/pdfbox/pdfbox/3.0.8/pdfbox-3.0.8.jar:$M2/org/apache/pdfbox/fontbox/3.0.8/fontbox-3.0.8.jar"
CP="$CP:$M2/org/apache/pdfbox/pdfbox-io/3.0.8/pdfbox-io-3.0.8.jar:$(find "$M2/commons-logging" -name '*.jar' | head -1)"
mkdir -p "$WORK/audit"
NOTE='Public regulatory text from the Massachusetts Department of Early Education and Care, converted with Apache PDFBox from the PDF the project owner downloaded on 2026-12-01. The wording is verbatim; only line wrapping, repeated page headers and footers, page numbers and "continued" markers were removed. Each "## " heading is one regulation passage (chunk) with its section label. Not legal advice. Source file:'

one() {  # <pdf> <out.md> <title> <prefix> <part> <source note>
  local txt="$WORK/$(basename "$2" .md).txt"
  java -cp "$CP" "$HERE/Extract.java" "$PDFS/$1" "$txt" 2>/dev/null
  AUDIT="$WORK/audit/$2.txt" python3 -I "$HERE/regs_to_md.py" "$txt" "$OUT/$2" "$3" "$4" "$5" "$NOTE $6" | head -1
  python3 -I "$HERE/verify_md.py" "$txt" "$OUT/$2" "$WORK/audit/$2.txt"
}

one "family-group-school-age-child-care-programs-606-cmr-7.pdf" eec-606-cmr-7.md \
  "606 CMR 7.00: Standards for the Licensure or Approval of Family Child Care; Small Group and School Age and Large Group and School Age Child Care Programs" \
  "606 CMR" 7 "family-group-school-age-child-care-programs-606-cmr-7.pdf (Mass. Register #1459, 12/24/21)."
one "606cmr15.pdf" eec-606-cmr-15.md \
  "606 CMR 15.00: Early Education and Out of School Time Capital Fund Program" "606 CMR" 15 "606cmr15.pdf."
one "Chapter 14.00 Criminal Offender and Other Background Record Checks.pdf" eec-606-cmr-14.md \
  "606 CMR 14.00: Criminal Offender and Other Background Record Checks" "606 CMR" 14 \
  "Chapter 14.00 Criminal Offender and Other Background Record Checks.pdf (Westlaw export, current through Mass. Register No. 1467, April 15, 2022)."
one "606 CMR 10 Child Care Financial Assistance 1-1-26.pdf" eec-606-cmr-10.md \
  "606 CMR 10.00: Child Care Financial Assistance" "606 CMR" 10 \
  "606 CMR 10 Child Care Financial Assistance 1-1-26.pdf (unofficial courtesy copy, effective January 1, 2026)."
one "102cmr1.pdf" occs-102-cmr-1.md \
  "102 CMR 1.00: Enforcement Standards and Definitions for Licensure or Approval" "102 CMR" 1 "102cmr1.pdf."
one "606 CMR 5.00 Adoption & Placement Regs Effective Mar 9 2018.pdf" eec-606-cmr-5.md \
  "606 CMR 5.00: Standards for the Licensure or Approval of Agencies Offering Child Placement and Adoption Services" \
  "606 CMR" 5 "606 CMR 5.00 Adoption & Placement Regs Effective Mar 9 2018.pdf."
one "2026.04.30 Residential programs serving children and teen parents (606 CMR 3).pdf" eec-606-cmr-3.md \
  "606 CMR 3.00: Standards for the Licensure of Residential Programs Serving Residents and Young Parents" \
  "606 CMR" 3 "2026.04.30 Residential programs serving children and teen parents (606 CMR 3).pdf (dated 2026-04-30)."

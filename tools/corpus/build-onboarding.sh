#!/usr/bin/env bash
# Rebuilds the onboarding-ma corpus from the source PDFs (see README.md).
# usage: tools/corpus/build-onboarding.sh <folder with the PDFs, e.g. sources/onboarding-ma> <work folder>
set -euo pipefail
PDFS="$1"; WORK="$2"
HERE="$(cd "$(dirname "$0")" && pwd)"
OUT="$HERE/../../plugin-onboarding-ma/src/main/resources/onboarding-ma/corpus"
M2="${M2_REPO:-$HOME/.m2/repository}"
CP="$M2/org/apache/pdfbox/pdfbox/3.0.8/pdfbox-3.0.8.jar:$M2/org/apache/pdfbox/fontbox/3.0.8/fontbox-3.0.8.jar"
CP="$CP:$M2/org/apache/pdfbox/pdfbox-io/3.0.8/pdfbox-io-3.0.8.jar:$(find "$M2/commons-logging" -name '*.jar' | head -1)"
mkdir -p "$WORK"
for pdf in "$PDFS"/*.pdf; do
  java -cp "$CP" "$HERE/Extract.java" "$pdf" "$WORK/$(basename "$pdf" .pdf).txt" 2>/dev/null
done
python3 -I "$HERE/build_onboarding.py" "$HERE/onboarding-passages.json" "$WORK" "$OUT"

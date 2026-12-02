"""Convert PDFBox page text of a Massachusetts regulation into Markdown, one '## ' passage per
section intro and per numbered subsection. Wording is verbatim: only line wrapping, repeated
page headers/footers, page numbers and 'continued' markers are removed.

usage: regs_to_md.py <pages.txt> <out.md> <title> <prefix e.g. '606 CMR'> <part e.g. '7'> <source note>
"""
import os, re, sys
from collections import Counter

src, out, title, prefix, part, note = sys.argv[1:7]
pages = re.split(r"^=====PAGE \d+=====$", open(src, encoding="utf-8").read(), flags=re.M)[1:]
P = re.escape(part)
section_re = re.compile(rf"^{P}\.(\d\d):\s*(.+?)\s*$")
fixed_drop = [
    re.compile(rf"^{P}\.\d\d:\s+continued\s*$"),
    re.compile(r"^\(Mass\. Register #\d+ [\d/]+\)\s*$"),
    re.compile(r", \d+ MA ADC [\d.]+\s*$"),                  # Westlaw page header
    re.compile(r"^\d+\.\d\d: .+, \d+ CMR \d+\.\d\d\s*$"),        # 606 CMR 10 page header
    re.compile(r"^\d+\s+\d{1,2}-\d{1,2}-\d{4} PUBLISHED\s*$"),      # 606 CMR 5 running header
    re.compile(r"^Mass\. Regs\. Code tit\."),
    re.compile(r"^\d+ CMR \d+\.\d\d\s*$"),
    re.compile(r"^(Currentness|End of Document|Credits)\s*$"),
    re.compile(r"^The Massachusetts Administrative Code titles are current through"),
    re.compile(r"^be more current; see credits for details\.\s*$"),
]
# Lines repeated on many pages are running headers/footers.
freq = Counter()
for pg in pages:
    for l in {l.strip() for l in pg.split("\n") if l.strip()}:
        freq[l] += 1
repeat = {l for l, n in freq.items() if n >= max(3, 0.3 * len(pages)) and not section_re.match(l)}

page_number = re.compile(r"^\.?\s*\d{1,3}\s*$")
dropped = Counter()
removed = []   # every line left out of the passages, for the audit
body = []
for pg in pages:
    lines = [l.strip() for l in pg.split("\n") if l.strip()]
    for i, s in enumerate(lines):
        edge = i == 0 or i == len(lines) - 1
        if s in repeat or any(p.search(s) for p in fixed_drop) or (edge and page_number.match(s)):
            dropped[s] += 1
            removed.append(s)
            continue
        body.append(s)

# Skip the title block and table of contents: start at the last "first section" heading that
# begins the body (the TOC lists it once, the body again).
firsts = [i for i, l in enumerate(body) if section_re.match(l) and section_re.match(l).group(1) == "01"]
start = firsts[1] if len(firsts) > 1 and firsts[1] - firsts[0] < 80 else firsts[0]
preamble = body[:start]
removed += preamble
body = body[start:]

sub_re = re.compile(r"^\((\d+)\)\s*(.*)$")
item_re = re.compile(r"^(\(([a-z]{1,4}|\d+)\)|\d+\.|[a-z]\.)\s")
SMALL = {"with", "between", "among", "from", "into", "under", "upon"}

def is_title(text):
    return all(not (len(w) > 3 and w[0].islower() and w not in SMALL) for w in text.split())

passages, cur, next_sub, seen = [], None, 1, set()
for l in body:
    m = section_re.match(l)
    if m and m.group(2) != "continued":
        removed.append(l)                                   # the title moves into the ## heading
        if m.group(1) in seen and cur == m.group(1):
            continue                                        # repeated heading (Westlaw)
        seen.add(m.group(1))
        cur, next_sub = m.group(1), 1
        passages.append((f"{prefix} {part}.{cur} {m.group(2)}", []))
        continue
    if l == "REGULATORY AUTHORITY":
        removed.append(l)
        passages.append((f"{prefix} {part}.00 Regulatory Authority", []))
        cur = None
        continue
    m = sub_re.match(l)
    if m and cur and int(m.group(1)) == next_sub:
        next_sub += 1
        h = re.match(r"^([A-Z][^.]{1,90}?)\.\s", m.group(2) + " ")
        if h and not is_title(h.group(1)):
            h = None
        passages.append((f"{prefix} {part}.{cur}({m.group(1)})" + (f" {h.group(1).strip()}" if h else ""), [l]))
        continue
    passages[-1][1].append(l)

def reflow(ls):
    paras = []
    for l in ls:
        t = re.sub(r"[ \t]{2,}", " ", l)
        if paras and not item_re.match(t):
            prev = paras[-1]
            paras[-1] = prev + t if re.search(r"\w-$", prev) and re.match(r"^[a-z]", t) else prev + " " + t
        else:
            paras.append(t)
    return "\n\n".join(paras)

with open(out, "w", encoding="utf-8") as f:
    f.write(f"# {title}\n\n{note}\n\n")
    for label, ls in passages:
        if ls:
            f.write(f"## {label}\n\n{reflow(ls)}\n\n")
if os.environ.get("AUDIT"):
    open(os.environ["AUDIT"], "w", encoding="utf-8").write("\n".join(removed))
print(f"{out}: {len(passages)} passages; preamble {len(preamble)} lines")
print("dropped:", [(l[:70], n) for l, n in dropped.most_common(12)])

"""Audit one converted file: the md must add no word, and every word it drops must come from
a line the converter reported as removed (headers, footers, page numbers, TOC, section titles)."""
import re, sys, difflib
from collections import Counter
pages_txt, md_path, audit_path = sys.argv[1:4]
W = lambda t: re.findall(r"[^\W_]+", t)
raw = re.sub(r"^=====PAGE \d+=====$", "", open(pages_txt, encoding="utf-8").read(), flags=re.M)
md = open(md_path, encoding="utf-8").read()
md = "## " + md.split("\n## ", 1)[1]              # drop the title + source header
md = re.sub(r"^## .*$", "", md, flags=re.M)        # headings repeat section titles, audited as removed
a, b = W(raw), W(md)
added, removed = Counter(), Counter()
for op in difflib.SequenceMatcher(a=a, b=b, autojunk=False).get_opcodes():
    tag, i1, i2, j1, j2 = op
    if tag in ("replace", "insert"): added.update(b[j1:j2])
    if tag in ("replace", "delete"): removed.update(a[i1:i2])
explained = Counter(W(open(audit_path, encoding="utf-8").read()))
unexplained = removed - explained
print(f"{md_path.split('/')[-1]}: raw {len(a)} words, md {len(b)}; added {sum(added.values())} {list(added)[:10]}; "
      f"removed {sum(removed.values())}, unexplained {sum(unexplained.values())} {list(unexplained.items())[:10]}")

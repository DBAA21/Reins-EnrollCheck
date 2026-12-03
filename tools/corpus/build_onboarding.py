"""Builds the onboarding-ma corpus: verbatim excerpts of the onboarding source documents (see README.md).

usage: python3 -I tools/corpus/build_onboarding.py <spec.json> <folder with the extracted .txt files> <corpus out dir>

Each passage is the source text from its first phrase to its last phrase, after the source has been normalized:
page markers and the source's running headers cut out (wherever they occur in a line), lines joined (a word wrapped at its hyphen stays one
word), bullet glyphs and (for web pages) link
targets removed, whitespace collapsed. A passage's "drop" phrases (column headings of a printed web page that
land mid-sentence) are removed. Nothing is ever added: the script checks that every passage, with its drops put
back, is a substring of the normalized source, and prints what it removed."""
import json, re, sys
from pathlib import Path

spec_path, txt_dir, out_dir = sys.argv[1:4]
spec = json.loads(Path(spec_path).read_text(encoding="utf-8"))
out = Path(out_dir); out.mkdir(parents=True, exist_ok=True)

def normalize(src):
    cfg = spec["sources"][src]
    raw = Path(txt_dir, Path(cfg["pdf"]).with_suffix(".txt").name).read_text(encoding="utf-8")
    kept = []
    for line in raw.splitlines():
        if re.match(r"^=====PAGE \d+=====$", line):
            continue
        # A printed page's header can sit at the start of a line or run into it, so it is cut wherever it occurs.
        for h in cfg["headers"]:
            line = re.sub(h, " ", line)
        kept.append(line)
    # Join wrapped lines; a line that ends in a hyphen inside a word ("self-" / "employed") joins without a space.
    text = ""
    for line in kept:
        line = line.strip()
        if not line:
            continue
        if text.endswith("-") and line[:1].islower():
            text += line
        else:
            text += (" " if text else "") + line
    text = text.replace("●", " ").replace("☐", " ").replace("\t", " ")
    if cfg["web"]:
        text = re.sub(r"\((?:https?:|/)[^)]*\)", " ", text)
    return re.sub(r"\s+", " ", text).strip()

texts = {s: normalize(s) for s in spec["sources"]}
by_source = {}
for p in spec["passages"]:
    t = texts[p["source"]]
    # "after": the first phrase is searched for only after this phrase (when the same words occur earlier).
    base = 0
    if "after" in p:
        base = t.find(p["after"])
        if base < 0:
            sys.exit(f"{p['label']}: 'after' phrase not found: {p['after']!r}")
    i = t.find(p["start"], base)
    if i < 0:
        sys.exit(f"{p['label']}: first phrase not found: {p['start']!r}")
    j = t.find(p["end"], i)
    if j < 0:
        sys.exit(f"{p['label']}: last phrase not found after the first: {p['end']!r}")
    excerpt = t[i:j + len(p["end"])]
    for d in p.get("drop", []):
        if d not in excerpt:
            sys.exit(f"{p['label']}: drop phrase not in the excerpt: {d!r}")
        excerpt = excerpt.replace(d, " ", 1)
    excerpt = re.sub(r"\s+", " ", excerpt).strip()
    by_source.setdefault(p["source"], []).append((p["label"], excerpt, p.get("drop", [])))

for src, passages in by_source.items():
    cfg = spec["sources"][src]
    md = [f"# {cfg['title']}", "", f"{spec['note']} Source file: sources/onboarding-ma/{cfg['pdf']}.", ""]
    for label, excerpt, drops in passages:
        md += [f"## {label}", "", excerpt, ""]
    Path(out, f"{src}.md").write_text("\n".join(md), encoding="utf-8")
    words = sum(len(e.split()) for _, e, _ in passages)
    dropped = [d for _, _, ds in passages for d in ds]
    print(f"{src}.md: {len(passages)} passages, {words} words, added 0, dropped side headings {dropped}")

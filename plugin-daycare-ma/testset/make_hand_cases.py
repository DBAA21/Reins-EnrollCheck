"""Builds the five hand-written daycare hard cases (D2) from the clean packet dc-g01.

Run after regenerating: python3 -I plugin-daycare-ma/testset/make_hand_cases.py plugin-daycare-ma/testset/packets

Names and dates are read from dc-g01's truth.json, so the cases follow a regenerated dc-g01.
"""
import datetime as dt
import json
import shutil
import sys
from pathlib import Path

root = Path(sys.argv[1])           # plugin-daycare-ma/testset/packets
base = root / "dc-g01"
truth0 = json.loads((base / "truth.json").read_text())
manifest0 = json.loads((base / "manifest.json").read_text())
as_of = dt.date.fromisoformat(manifest0["asOfDate"])
name = truth0["d1"]["fields"]["childName"]                   # e.g. "Parker Kai Sample"
dob_iso = truth0["d2"]["fields"]["childDateOfBirth"]          # ISO on the immunization record
dob = dt.date.fromisoformat(dob_iso)
age = as_of.year - dob.year - ((as_of.month, as_of.day) < (dob.month, dob.day))


def long(d):
    return f"{d:%B} {d.day}, {d.year}"


def make(pid, note, issues, edit):
    d = root / pid
    if d.exists():
        shutil.rmtree(d)
    shutil.copytree(base, d)
    m = json.loads((d / "manifest.json").read_text())
    m["packetId"] = pid
    t = json.loads((d / "truth.json").read_text())
    edit(d, m, t)
    for fname, obj in [("manifest.json", m), ("truth.json", t),
                       ("expected.json", {"packetId": pid, "source": "hand-written", "note": note, "issues": issues})]:
        (d / fname).write_text(json.dumps(obj, indent=2, ensure_ascii=False) + "\n")


def sub(d, file, old, new):
    p = d / file
    s = p.read_text()
    assert old in s, (file, old)
    p.write_text(s.replace(old, new))


# h01: one date of birth written four ways; nothing is wrong.
def h01(d, m, t):
    day_month = f"{dob.day} {dob:%B} {dob.year}"
    short = f"{dob:%b} {dob.day}, {dob.year}"
    sub(d, "immunization_record.md", f"Date of birth: {dob_iso}", f"Date of birth: {day_month}")
    sub(d, "enrollment_agreement.md", f"Date of birth: {long(dob)}", f"Date of birth: {short}")
    t["d2"]["fields"]["childDateOfBirth"] = day_month
    t["d4"]["fields"]["childDateOfBirth"] = short


make("dc-h01", "Clean. The child's date of birth is written in four formats (long, US, day-month-year, short month); "
     "they are the same date, so DC-05 must not fire.", [], h01)

# h02: a nickname on the exam form instead of the legal name.
first, last = name.split()[0], name.split()[-1]
nick = f"{first[:4]}ie {last}"


def h02(d, m, t):
    sub(d, "physical_exam.md", f"Child's name: {name}", f"Child's name: {nick}")
    t["d3"]["fields"]["childName"] = nick


make("dc-h02", f"The physical exam statement names the child by a nickname ('{nick}') instead of the legal name "
     f"('{name}') on the other records. The records disagree on the child's name (DC-05).",
     [{"requirementId": "DC-05", "type": "INCONSISTENT"}], h02)


# h03: the declared type is wrong. The exam statement is declared as the enrollment agreement,
# and the real agreement is not in the packet.
def h03(d, m, t):
    (d / "enrollment_agreement.md").unlink()
    m["documents"] = [x for x in m["documents"] if x["documentId"] != "d4"]
    for x in m["documents"]:
        if x["documentId"] == "d3":
            x["type"] = "enrollment-agreement"
    del t["d4"]


make("dc-h03", "Declared type differs from the real type: the physical exam statement (d3) is declared as an "
     "enrollment agreement, and no enrollment agreement is in the packet. The exam is present and valid; the "
     "agreement is missing (DC-04). A reviewer that trusts declared types reports DC-02 MISSING instead.",
     [{"requirementId": "DC-04", "type": "MISSING"}], h03)

# h04: a contradiction only reading can catch: the exam text describes a much older child.
exam_long = truth0["d3"]["fields"]["examDate"]
claimed = age + 6


def h04(d, m, t):
    sentence = f"This child had a complete physical examination on {exam_long}."
    sub(d, "physical_exam.md", sentence,
        f"{sentence} {first} is a healthy {claimed}-year-old and is cleared for all school-age activities.")


make("dc-h04", f"Semantic inconsistency: every field matches, but the exam statement describes a {claimed}-year-old, "
     f"while the date of birth ({dob_iso}) makes the child {age}. Only reading the text catches it (DC-05, d3).",
     [{"requirementId": "DC-05", "type": "INCONSISTENT", "documentId": "d3"}], h04)

# h05: dates on the edge of the 12-month window.
edge = as_of.replace(year=as_of.year - 1)                     # exactly 12 months before: still valid
past = edge - dt.timedelta(days=1)                           # one day past 12 months: expired
cert_iso = truth0["d2"]["fields"]["certificationDate"]


def h05(d, m, t):
    sub(d, "physical_exam.md", f"on {exam_long}.", f"on {long(edge)}.")
    t["d3"]["fields"]["examDate"] = long(edge)
    sub(d, "immunization_record.md", f"Date: {cert_iso}", f"Date: {past.isoformat()}")
    t["d2"]["fields"]["certificationDate"] = past.isoformat()


make("dc-h05", f"Near the deadline, as of {as_of}: the exam on {edge} is exactly 12 months old and still valid; the "
     f"immunization certification of {past} is one day past 12 months (DC-01 EXPIRED, d2).",
     [{"requirementId": "DC-01", "type": "EXPIRED", "documentId": "d2"}], h05)
print("ok")

"""Builds the five hand-written daycare hard cases (D2) from the clean packet dc-g01.

Run after regenerating: python3 -I plugin-daycare-ma/testset/make_hand_cases.py plugin-daycare-ma/testset/packets
"""
import json, shutil, sys
from pathlib import Path

root = Path(sys.argv[1])           # plugin-daycare-ma/testset/packets
base = root / "dc-g01"

def make(pid, note, issues, edit):
    d = root / pid
    if d.exists():
        shutil.rmtree(d)
    shutil.copytree(base, d)
    m = json.loads((d / "manifest.json").read_text()); m["packetId"] = pid
    t = json.loads((d / "truth.json").read_text())
    edit(d, m, t)
    for name, obj in [("manifest.json", m), ("truth.json", t),
                      ("expected.json", {"packetId": pid, "source": "hand-written", "note": note, "issues": issues})]:
        (d / name).write_text(json.dumps(obj, indent=2, ensure_ascii=False) + "\n")

def sub(d, file, old, new):
    p = d / file; s = p.read_text(); assert old in s, (file, old); p.write_text(s.replace(old, new))

# h01: one date of birth written four ways; nothing is wrong.
def h01(d, m, t):
    sub(d, "immunization_record.md", "Date of birth: 2022-11-30", "Date of birth: 30 November 2022")
    sub(d, "enrollment_agreement.md", "Date of birth: November 30, 2022", "Date of birth: Nov 30, 2022")
    t["d2"]["fields"]["childDateOfBirth"] = "30 November 2022"
    t["d4"]["fields"]["childDateOfBirth"] = "Nov 30, 2022"
make("dc-h01", "Clean. The child's date of birth is written in four formats (ISO, long, short month, US); "
     "they are the same date, so DC-05 must not fire.", [], h01)

# h02: a nickname on the exam form instead of the legal name.
def h02(d, m, t):
    sub(d, "physical_exam.md", "Child's name: Parker Kai Sample", "Child's name: Parks Sample")
    t["d3"]["fields"]["childName"] = "Parks Sample"
make("dc-h02", "The physical exam statement names the child by a nickname ('Parks Sample') instead of the legal "
     "name on the other records. The records disagree on the child's name (DC-05).",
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
def h04(d, m, t):
    sub(d, "physical_exam.md", "This child had a complete physical examination on June 11, 2026.",
        "This child had a complete physical examination on June 11, 2026. Parker is a healthy 8-year-old "
        "and is cleared for all school-age activities.")
make("dc-h04", "Semantic inconsistency: every field matches, but the exam statement describes an 8-year-old, "
     "while the date of birth (2022-11-30) makes the child 3. Only reading the text catches it (DC-05, d3).",
     [{"requirementId": "DC-05", "type": "INCONSISTENT", "documentId": "d3"}], h04)

# h05: dates on the edge of the 12-month window.
def h05(d, m, t):
    sub(d, "physical_exam.md", "on June 11, 2026.", "on September 1, 2025.")
    t["d3"]["fields"]["examDate"] = "September 1, 2025"
    sub(d, "immunization_record.md", "Date: 2025-11-09", "Date: 2025-08-31")
    t["d2"]["fields"]["certificationDate"] = "2025-08-31"
make("dc-h05", "Near the deadline, as of 2026-09-01: the exam on 2025-09-01 is exactly 12 months old and still "
     "valid; the immunization certification of 2025-08-31 is one day past 12 months (DC-01 EXPIRED, d2).",
     [{"requirementId": "DC-01", "type": "EXPIRED", "documentId": "d2"}], h05)
print("ok")

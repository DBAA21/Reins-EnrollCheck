"""Builds the five hand-written onboarding hard cases (D2) from the first clean generated packet.

Run after regenerating, from this plugin's folder: python3 -I testset/make_hand_cases.py testset/packets

Every edit replaces a value on the page and in truth.json together, so truth values stay verbatim quotes.
"""
import datetime as dt
import json
import shutil
import sys
from pathlib import Path

root = Path(sys.argv[1])           # testset/packets
base = next(p for p in sorted(root.glob("ob-g*"))
            if json.loads((p / "expected.json").read_text())["issues"] == [])
truth0 = json.loads((base / "truth.json").read_text())
FILES = {"d1": "form_i9.md", "d2": "form_w4.md", "d3": "form_m4.md", "d4": "pfml_notice.md", "d5": "new_hire_report.md"}


def us(d):
    return f"{d.month}/{d.day}/{d.year}"


def long(d):
    return f"{d:%B} {d.day}, {d.year}"


class Case:
    def __init__(self, pid):
        self.dir = root / pid
        if self.dir.exists():
            shutil.rmtree(self.dir)
        shutil.copytree(base, self.dir)
        self.m = json.loads((self.dir / "manifest.json").read_text())
        self.m["packetId"] = pid
        self.t = json.loads((self.dir / "truth.json").read_text())

    def text(self, doc, old, new):
        f = self.dir / FILES[doc]
        s = f.read_text()
        assert old in s, (doc, old)
        f.write_text(s.replace(old, new, 1))

    def field(self, doc, name, new):
        self.text(doc, self.t[doc]["fields"][name], new)
        self.t[doc]["fields"][name] = new

    def start(self, d):
        old = dt.date.fromisoformat(self.m["applicant"]["startDate"])
        self.m["applicant"]["startDate"] = d.isoformat()
        self.text("d1", "First day of employment: " + old.isoformat(), "First day of employment: " + d.isoformat())
        self.field("d5", "firstDayOfWork", us(d))

    def save(self, note, issues):
        for name, obj in [("manifest.json", self.m), ("truth.json", self.t),
                          ("expected.json", {"packetId": self.m["packetId"], "source": "hand-written", "note": note,
                                             "issues": issues})]:
            (self.dir / name).write_text(json.dumps(obj, indent=2, ensure_ascii=False) + "\n")


# h01: the employee declined the PFML notice and did not sign: a recorded decline is enough (OB-05). Clean.
c = Case("ob-h01")
c.field("d4", "acknowledgment", "I decline to acknowledge receipt of this notice")
c.text("d4", "Employee signature: " + c.t["d4"]["fields"]["employeeSignature"], "Employee signature: ")
c.t["d4"]["fields"]["employeeSignature"] = None
c.save("PFML notice declined and unsigned: a recorded decline satisfies OB-05", [])

# h02: a nickname on the W-4 (first name cut to three letters): the forms disagree (OB-07).
c = Case("ob-h02")
full = c.t["d2"]["fields"]["employeeName"]
first, last = full.split(" ", 1)
c.field("d2", "employeeName", first[:3] + " " + last)
c.save("W-4 uses a short form of the first name", [{"requirementId": "OB-07", "type": "INCONSISTENT"}])

# h03: the W-4 is declared as Form M-4, and the real M-4 is missing. Truth: the M-4 is missing (OB-04).
c = Case("ob-h03")
c.m["documents"] = [d for d in c.m["documents"] if d["documentId"] != "d3"]
for d in c.m["documents"]:
    if d["documentId"] == "d2":
        d["type"] = "form-m4"
(c.dir / FILES["d3"]).unlink()
del c.t["d3"]
c.save("W-4 declared as Form M-4; the real M-4 is missing", [{"requirementId": "OB-04", "type": "MISSING"}])

# h04: every deadline met on its last day. Start Thursday 2026-10-01: Section 2 Tuesday 10-06 (third business day,
# across a weekend), new-hire report 10-15 (day 14), PFML notice 10-31 (day 30). Clean.
c = Case("ob-h04")
s = dt.date(2026, 10, 1)
c.start(s)
c.field("d1", "section1Date", s.isoformat())
c.field("d1", "section2Date", dt.date(2026, 10, 6).isoformat())
c.field("d2", "signatureDate", us(dt.date(2026, 9, 28)))
c.field("d3", "signatureDate", us(dt.date(2026, 9, 28)))
c.field("d4", "noticeDate", long(dt.date(2026, 10, 31)))
c.field("d5", "filingDate", us(dt.date(2026, 10, 15)))
c.save("every deadline met on its last day (Section 2 across a weekend)", [])

# h05: start Friday 2026-10-02; Section 2's third business day is Wednesday 10-07; done Thursday 10-08 (OB-02).
c = Case("ob-h05")
s = dt.date(2026, 10, 2)
c.start(s)
c.field("d1", "section1Date", s.isoformat())
c.field("d1", "section2Date", dt.date(2026, 10, 8).isoformat())
c.field("d2", "signatureDate", us(dt.date(2026, 9, 29)))
c.field("d3", "signatureDate", us(dt.date(2026, 9, 29)))
c.field("d4", "noticeDate", long(dt.date(2026, 10, 9)))
c.field("d5", "filingDate", us(dt.date(2026, 10, 9)))
c.save("Section 2 one business day late across a weekend", [{"requirementId": "OB-02", "type": "LATE", "documentId": "d1"}])
print("built ob-h01..ob-h05 from", base.name)

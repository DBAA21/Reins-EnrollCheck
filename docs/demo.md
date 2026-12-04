# Live demo script

The SPEC section 11 live demo, about 10 minutes, all in the browser:
childcare packet → findings → approval → audit log → onboarding packet, with no code change in between.

Status: the API half of every step was run on 2026-12-03 with the offline LLM (appendix). The browser half waits
for the frontend (`frontend/`) to be committed and connected to the API. Check each step in the browser then, and
update the screen and button names below if they differ.

## Before the demo (operator)

1. Build once: `mvn -q -DskipTests package`.
2. Start a clean server. Pick one:
   - offline, free and repeatable: `java -jar enrollcheck-web/target/enrollcheck-web.jar --enrollcheck.web.data-dir=/tmp/ec-demo`
   - with the platform default model (costs a few cents per packet; owner approval): `set -a; source .env; set +a`
     (`.env` holds `ANTHROPIC_API_KEY` and `ENROLLCHECK_LLM_MODEL`; no model is pinned, D18), then the same command
     with `--enrollcheck.web.llm=claude`.
3. Open http://127.0.0.1:8080 in Chrome. Keep a second window signed in as the admin (`alex` / `alex-demo`).
4. Have these folders open in Finder, ready to drag:
   - `plugin-daycare-ma/samples/missing-exam` (three documents; the physical exam is missing)
   - `plugin-onboarding-ma/samples/missing-i9` (four documents; Form I-9 is missing)
5. Applicant answers to type (synthetic people only):
   - childcare: child *Jordan Avery Sample*, born *2023-05-17*, start *2026-09-08*, parent *Casey Sample*,
     *casey@example.org*
   - onboarding: *Lena Specimen*, born *2002-01-23*, start *2026-09-12*, resident, *Lena.Specimen@example.org*

With the offline LLM the findings come from the code checks only (presence, dates, signatures). With Claude, evidence
quotes also appear, and the document viewer highlights them.

## Script

| # | Do | The audience sees | If it goes wrong |
| --- | --- | --- | --- |
| 1 | Sign in as `dana` / `dana-demo` | The Packets list. Signed out, only the sign-in page shows | Wrong password: the page says so. Use the admin window |
| 2 | **New packet** → choose *Childcare enrollment (Massachusetts)* | The form built from the plugin: child, date of birth, start date, parent, email | — |
| 3 | Fill the form, drag in the three childcare files, tag each type, **Start review** | Live steps: Reading → Looking up → Checking → Double-checking → Preparing | Stuck over 2 minutes: reload; the packet keeps its state. Failed: **Retry review** |
| 4 | Read the findings | *Missing: Physical examination statement is missing.*, Double-checked, its rule; the date of birth hidden | — |
| 5 | Select the rule name | Side panel with the regulation passage and its section | — |
| 6 | **Approvals** → select the request | One request to *casey@example.org*, its age, and the full draft | Not listed: the review hasn't finished; go back to step 3 |
| 7 | **Approve and send** | Success message; the request moves to Approved; the packet is done | — |
| 8 | **Outbox** | The approved email, labeled *simulated, not sent* | — |
| 9 | Back on the packet, open the face sheet from the document list | The viewer at page 1; the date of birth hidden with **Show date of birth**. The immunization record opens fully hidden as health details. With Claude, quoted evidence is highlighted | — |
| 10 | **Show date of birth**, then wait | The value shows, then hides again after 60 s | Showing a value works only once the review has finished (step 7); before that the API answers 409 |
| 11 | Packet → **Audit log**, filter to decisions | *dana approved the document request* and *dana showed a hidden value*, with times; **Show technical details** on one row | — |
| 12 | **New packet** → choose *Employee onboarding (Massachusetts)* | A different form (employee, date of birth, start date, residency, email) from the second plugin. No code changed | — |
| 13 | Upload the four onboarding files, **Start review** | *Missing: Form I-9 is missing.* (for Section 1 and Section 2), a request to the employee | — |
| 14 | Close: `git diff --stat m4-baseline -- enrollcheck-core/src/main` | Empty: adding the second domain changed no core code. The full M4 check, with tests and web, is in `docs/core-changes.md` | — |

## Appendix: the same flow through the API

What the browser does, step by step, as `curl` calls. Run on 2026-12-03 against the offline LLM with an empty data folder (that run used
`--server.port=8091`; the commands below use the default port). The results are copied below each step.

```sh
B=http://127.0.0.1:8080; J=/tmp/ec-cookies
curl -s -c $J -H 'Content-Type: application/json' -d '{"name":"dana","password":"dana-demo"}' $B/api/login
# {"name":"dana","role":"STAFF"}

S=plugin-daycare-ma/samples/missing-exam
curl -s -b $J -F pluginId=daycare-ma \
  -F 'applicant={"childName":"Jordan Avery Sample","childDateOfBirth":"2023-05-17","enrollmentStartDate":"2026-09-08","parentName":"Casey Sample","parentEmail":"casey@example.org"}' \
  -F 'documentTypes={"face_sheet.md":"emergency-contacts","immunization_record.md":"immunization-record","enrollment_agreement.md":"enrollment-agreement"}' \
  -F files=@$S/face_sheet.md -F files=@$S/immunization_record.md -F files=@$S/enrollment_agreement.md $B/api/packets
# {"packetId":"p-a3a0021a"}
ID=p-a3a0021a   # the packetId from the answer above

curl -s -b $J $B/api/packets/$ID
# status NEEDS_APPROVAL; finding DC-02:presence#1 MISSING VERIFIED "Physical examination statement is missing."
# action p-a3a0021a~a1 PENDING_APPROVAL

curl -s -b $J $B/api/packets/$ID/documents/d1/pages
# "Child face sheet with emergency contacts", face_sheet.md, 1 page; highlights []; sensitive [dob "2023-05-17"]
# (documents/d2/pages, the immunization record, comes back as one health range over the whole page)
curl -s -o /dev/null -w '%{http_code}' -b $J $B/api/packets/$ID/documents/d1
# 409: the original file opens only once the review has finished

curl -s -b $J -H 'Content-Type: application/json' -d '{"decision":"APPROVE"}' "$B/api/approvals/$ID~a1"
# 200; the packet becomes DONE

curl -s -D - -o face_sheet.md -b $J $B/api/packets/$ID/documents/d1
# 200, Content-Type: text/markdown;charset=UTF-8, Content-Disposition: inline; filename="face_sheet.md",
# X-Content-Type-Options: nosniff; the bytes equal the uploaded file

curl -s -b $J $B/api/packets/$ID/audit
# ... 37 APPROVAL_DECIDED "dana approved the document request" (dana)
#     38 ACTION_EXECUTED  "Document request saved to the outbox. Nothing was sent"
#     39 SESSION_COMPLETED "Review finished"
#     40 VALUE_REVEALED   "dana showed a hidden value: Original file" (dana)

curl -s -b $J $B/api/outbox
# p-a3a0021a~a1 EXECUTED

S=plugin-onboarding-ma/samples/missing-i9
curl -s -b $J -F pluginId=onboarding-ma \
  -F 'applicant={"employeeName":"Lena Specimen","dateOfBirth":"2002-01-23","startDate":"2026-09-12","residency":"resident","email":"Lena.Specimen@example.org"}' \
  -F 'documentTypes={"form_w4.md":"form-w4","form_m4.md":"form-m4","pfml_notice.md":"pfml-acknowledgment","new_hire_report.md":"new-hire-report"}' \
  -F files=@$S/form_w4.md -F files=@$S/form_m4.md -F files=@$S/pfml_notice.md -F files=@$S/new_hire_report.md $B/api/packets
# NEEDS_APPROVAL; OB-01 and OB-02 MISSING "Form I-9 is missing."; documents/d1/pages: "Form W-4", form_w4.md
```

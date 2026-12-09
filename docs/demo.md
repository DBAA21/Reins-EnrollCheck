# Live demo script: two organizations

The requirements section 15 live demo, about 10 minutes, all in the browser. Two organizations share one EnrollCheck
installation and never see each other's data:

childcare packet → issues cited as Regulation and as Your policy → the organization's own requirement ORG-1 →
approval and escalation → audit log → the second organization sees none of it → an onboarding packet with no frontend
change → each organization's time zone.

Status (2026-12-08): checked in the browser against `main` (04b3d4a) with the offline model, and updated for the
frontend demo polish (branch `demo-polish-frontend`): one row per missing document, names instead of internal IDs,
a regulation excerpt with **Show the whole section**, and the audit log opening on *Issues and decisions*. The email
text and the escalation wording come from the server and may still change. Run the script once before the audience
arrives and fix any wording here that differs. The staff and admin side of every screen is described in
[user-guide.md](user-guide.md).

## Before the demo (operator)

Environment variables are named here, never their values. Put the values in your git-ignored `.env` and load it with
`set -a; source .env; set +a`.

1. **Build once:** `mvn -q -DskipTests package` (also builds the frontend into the web jar).
2. **A throwaway database**, so the demo starts from the seed and leaves your own data alone. A separate compose
   project on another port gets its own empty volume:

   ```sh
   set -a; source .env; set +a
   POSTGRES_HOST_PORT=5433 docker compose -p ec-demo up -d postgres
   ```

   Afterwards: `docker compose -p ec-demo down -v` deletes only this demo database.
3. **Variables for the app** (names only):
   - From `.env`: `POSTGRES_USER`, `POSTGRES_PASSWORD`, `POSTGRES_MIGRATION_USER`, `POSTGRES_MIGRATION_PASSWORD`,
     `ENROLLCHECK_ADMIN_EMAIL`, `ENROLLCHECK_ADMIN_PASSWORD` (the platform admin), `ENROLLCHECK_SEED_PASSWORD` (the
     password of all four demo users; without it no demo organization is created).
   - Point the app at the demo database: `POSTGRES_URL=jdbc:postgresql://127.0.0.1:5433/enrollcheck`.
   - A throwaway file folder: `ENROLLCHECK_DATA_DIR`, for example a new empty folder under `/tmp`.
   - Knowledge in memory: `unset NEO4J_URI` for this shell. (With `NEO4J_URI` set, the shared regulations of both
     checklists must be ingested first with the CLI's `ingest` command, or every review ends *Review stopped*.)
   - Model: nothing to set for the offline model (free and repeatable). For the platform's real model add
     `ENROLLCHECK_WEB_LLM=claude`, `ANTHROPIC_API_KEY` and `ENROLLCHECK_LLM_MODEL` (costs a few cents per packet; the
     owner approves the spend).
4. **Start the app from the repo root** (the seed reads the sample policies from `samples/`), with short approval
   timers so a request escalates within the demo:

   ```sh
   java -Denrollcheck.approval.remind-every=2m -Denrollcheck.approval.escalate-after=2m \
     -jar enrollcheck-web/target/enrollcheck-web.jar
   ```

   A waiting request then gets approval reminders 2 and 4 minutes after its review and is escalated after 6 (the
   defaults are 5, 10 and 15 minutes). The app listens on port 8080; set `SERVER_PORT` to use another one (then use
   that port in the addresses below).
5. **What the seed creates** (local profile, `enrollcheck-web/src/main/resources/application-local.yml`):

   | Organization | Time zone | Org admin | Staff | Sample policy |
   | --- | --- | --- | --- | --- |
   | Demo organization | America/New_York | `orgadmin@example.org` | `staff@example.org` | `samples/org-knowledge/demo-organization/daycare-ma/enrollment-file-policy.md` (Immunization record review; Emergency contacts) |
   | Second demo organization | America/Los_Angeles | `orgadmin2@example.org` | `staff2@example.org` | `samples/org-knowledge/second-demo-organization/daycare-ma/enrollment-file-policy.md` (Physician's report; Parent signatures) |

   All three installed checklists are on in both organizations: *Childcare enrollment (Massachusetts)*, *Employee
   onboarding (Massachusetts)* and the stub *Library card application (example)*, which the demo doesn't use. The
   sample policies are indexed in the background at start.
6. **Two browser sessions.** Sign-in is per browser profile, so use a normal Chrome window for Demo organization and a
   private window (or another browser) for Second demo organization. Open http://127.0.0.1:8080 in both.
7. **Prepare (about 10 minutes before the audience):**
   - Window A as `orgadmin@example.org`: **Admin → Knowledge** shows *enrollment-file-policy.md* as *Ready · 3
     passages* under *Childcare enrollment (Massachusetts)*.
   - Window A as `staff@example.org`: upload one childcare packet for the escalation step (*Riley Example*, the same
     two files as below with the same **Document type** for each file (see 8), any dates and email) and leave its
     request undecided. It is escalated 6 minutes after its review, so before step 10. Then sign out and back in as
     `orgadmin@example.org` for step 1.
8. **Files to drag** (open in Finder), and the **Document type** to pick for each file in the list under the drop
   zone. Pick them: the offline model can't tell a document's type, so with *Let the review decide* every document
   counts as unknown and is reported *Missing* too. (With the real model the types can be left to the review.)
   - `plugin-daycare-ma/samples/missing-exam/`: `immunization_record.md` → *Immunization record*;
     `enrollment_agreement.md` → *Parent enrollment agreement and consents*. The face sheet stays out on purpose, for
     ORG-1; the physical exam isn't in the folder.
   - `plugin-onboarding-ma/samples/missing-i9/`: `form_m4.md` → *Form M-4*; `form_w4.md` → *Form W-4*;
     `new_hire_report.md` → *New-hire report filing record*; `pfml_notice.md` → *PFML notice acknowledgment*. Form I-9
     is missing.
9. **Applicant answers** (synthetic people only):
   - Childcare: child *Jordan Avery Sample*, born *2023-05-17*, first day *2026-09-08*, parent *Casey Sample*,
     *casey@example.org*.
   - Onboarding: *Lena Specimen*, born *2002-01-23*, first day *2026-09-12*, *lena.specimen@example.org*.

With the offline model the issues come from the code checks only (presence, dates, signatures), and ORG-1 is the
reliable way to show a *Your policy* citation. The document viewer opens from a document's name on the **Documents**
tab; with the real model, evidence quotes, page links into the viewer, and policy citations on other issues can also
appear. With the offline model a review finishes in well under a second; the live steps then stay on screen for about
1.5 seconds, all checked, before the packet page opens.

## Script

| # | Do | The audience sees | If it goes wrong |
| --- | --- | --- | --- |
| 1 | Window A, signed in as `orgadmin@example.org`. **Admin → Knowledge** | The header names *Org admin (demo)* and *Demo organization*. The organization's own *enrollment-file-policy.md*, *Ready · 3 passages* | *Waiting to index* or *Indexing*: wait; the list updates by itself. *Couldn't index*: the reason is shown; restart from a fresh database |
| 2 | **Admin → Requirements** → **Add a requirement** next to *Childcare enrollment (Massachusetts)*. Description *Emergency contacts on file: two contacts who aren't the child's parents*; Document type *Child face sheet with emergency contacts*; Your policy passage *Emergency contacts (enrollment-file-policy.md)* (the select also offers the whole document, *Demo organization: enrollment file policy (enrollment-file-policy.md)*, and *Immunization record review (enrollment-file-policy.md)*); **Add requirement** | Toast *Requirement added. New reviews check it.* The list shows **ORG-1**, *Added by your organization*. Point at a checklist row: *From the checklist*, and **Make stricter** but no way to loosen | The dialog says *Add a policy document first*: the policy isn't Ready yet (step 1) |
| 3 | Sign out; sign in as `staff@example.org`. **New packet** → *Childcare enrollment (Massachusetts)* | The form built from the checklist: child's name and date of birth, first day, parent's name and email | — |
| 4 | Fill in the form, drag in the two childcare files, pick each file's **Document type** (*Immunization record*, *Parent enrollment agreement and consents*), **Start review** | Live steps: *Reading documents → Looking up the rules → Checking requirements → Double-checking issues → Preparing document requests*, with elapsed time; with the offline model they show all checked for a moment; then the packet page | Stuck over 2 minutes: reload; the packet keeps its state. *Review stopped*: **Try again** |
| 5 | Read the **Issues** tab | *Family needs to provide 2 documents*; **Issues (2)**, under one *Not in packet* heading: *Missing* *Physical examination statement is missing.*, cited **Regulation:** (Rule DC-02 · 606 CMR 7.04(7)); and *Missing* *Child face sheet with emergency contacts is missing.*, shown once with two citations: **Regulation:** (Rule DC-03) and **Your policy:** *Emergency contacts on file: two contacts who aren't the child's parents* (Rule ORG-1 · Emergency contacts). *Looked in: Immunization record, Parent enrollment agreement and consents*; *Double-checked* | More issues, for example *Immunization record is missing*: a file's Document type was left on *Let the review decide* (see Before the demo, 8). Start a new packet with the types picked |
| 6 | Select the rule name of a Regulation issue, close the panel, then ORG-1's | The side panel: *Regulation*, the rule ID and section, a short excerpt of the section with **Show the whole section (n paragraphs)** to read all of it, and *Why this applies*. Then *Your policy* with the organization's own passage | Panel says it couldn't load: **Try again**; the issue stays in the list |
| 7 | **Documents** tab → applicant details: **Show date of birth**, then wait | The date of birth hidden as ••/••/••••, shown on request as entered (*2023-05-17*) with **Hide date of birth**, hidden again after 60 s | — |
| 8 | **Approvals** → **Waiting for approval** → the request to *Casey Sample* | To, Subject, the note *This is a draft for review. Nothing is saved to the outbox until it is approved.* (shown above the text, not part of the email), the text and *Based on these issues:* with each issue named once as a link; *Escalates at* a time in Eastern time. With the short timers maybe already *Approval reminder 1 of 2* | Not listed: the review hasn't finished; back to step 5. Reload the page to refresh the list |
| 9 | **Edit draft**, add a line, **Approve edited version** | Toast *Approved. Your edited version was saved to the outbox.* | *We couldn't save your decision*: try again in a minute. Escalated already (over 6 minutes since step 4): use step 10's story and approve the next one faster |
| 10 | **Escalated** tab → *Riley Example* (prepared earlier) | Tag *Escalated*, note *No decision after 2 approval reminders. An admin needs to decide.*, and *Escalated at* a time (6 minutes after Riley's review; the reminders came at 2 and 4 minutes). Explain: the Org admins and the escalation contact got a notice; a timeout never approves. Staff see no **Approve** or **Reject** here; signed in as `orgadmin@example.org`, the same request shows **Edit draft**, **Reject** and **Approve**: an Org admin can still decide it | Still under *Waiting for approval* with a reminder tag: it isn't due yet; show the tag and *Escalates at* instead. The timers need the laptop awake for the whole demo: plug in the charger (on battery, macOS can still sleep even with `caffeinate`), keep `caffeinate -dims` running in a terminal and don't close the lid. Timers don't count time the laptop sleeps: if it sleeps, every reminder and escalation comes due later by as long as it slept |
| 11 | **Outbox** | The approved request, *Saved* with a time, *Edited before approval by Staff (demo)*, under *EnrollCheck doesn't email anyone yet.* | — |
| 12 | Open Jordan's packet → **Open audit log**; then **Show**: *Decisions*; then *Approvals*; **Show technical details** on one row | The log opens on *Issues and decisions*: the review's start and end, the issues found, the second check naming each issue by its sentence, the document request and the decisions. Rows name the user by name: *Staff (demo) approved the document request after editing it* and *Staff (demo) showed a hidden value: date of birth*, with times in Eastern time. Riley's log shows *Approval reminder 1 sent*, *Approval reminder 2 sent*, *Escalated: nobody decided after the approval reminders*. *All events* adds every lookup step (*Looked up information* with what was looked up) | — |
| 13 | Copy the packet's address from the address bar | — | — |
| 14 | Window B (private), sign in as `staff2@example.org` | *Second demo organization* in the header. **Packets**, **Approvals** and **Outbox** hold none of Demo organization's packets, requests or saved requests | — |
| 15 | Paste the copied packet address into window B | *We couldn't find this packet*: the other organization's packet doesn't exist for this user | Shows the packet: stop the demo; isolation is broken (the isolation suite should have caught this) |
| 16 | Window B: sign out, sign in as `orgadmin2@example.org` → **Admin → Requirements**, then **Add a requirement** and open the passage select; **Cancel** | No ORG-1. The passages offered are this organization's own (*Physician's report*, *Parent signatures*), not Demo organization's | — |
| 17 | Window B: **New packet** → *Employee onboarding (Massachusetts)*; fill in Lena's answers, drag in the four onboarding files, pick each file's **Document type** (*Form M-4*, *Form W-4*, *New-hire report filing record*, *PFML notice acknowledgment*), **Start review** | A different form (employee name, date of birth, first day of work, email) from the second checklist. *Employee needs to provide 1 document*: one *Missing* row, *Form I-9 is missing.*, citing both I-9 requirements (Rule OB-01 and Rule OB-02), and a request to the employee. No code or frontend change was needed for the second checklist | Six issues: the Document types were left on *Let the review decide*; start a new packet with the types picked |
| 18 | Window B: **Admin → Settings**; window A: **Admin → Settings** (sign in as `orgadmin@example.org`) | *Pacific (America/Los_Angeles)* vs *Eastern (America/New_York)*. On **Packets**, Lena's packet (just uploaded) shows a time three hours earlier than Jordan's in window A, though it came later. The *As of* date of each review is "today" in that organization's zone, so the two differ only when the demo runs near midnight | — |
| 19 | Optional, closing: in a terminal, `cd frontend && npm run check:domain` | *No domain words in the frontend source (fixtures exempt).* The frontend names no checklist; everything checklist-specific came from the server | — |

Optional extras if there is time:

- Sign in as the platform admin (`ENROLLCHECK_ADMIN_EMAIL`): **Organizations** lists both organizations with user
  counts and checklists, and **Installed checklists**. Rows aren't links: the platform admin can't read any
  organization's packets.
- Window B as `orgadmin2@example.org`: **Make stricter** on the physical exam requirement (DC-02), 6 months, citing
  *Physician's report*. Window A's requirements don't change.

## After the demo

- `docker compose -p ec-demo down -v` and delete the `ENROLLCHECK_DATA_DIR` folder you used.
- Escalation notices aren't shown in the browser in this version; they are stored for the organization
  (`GET /api/outbox/notices`).

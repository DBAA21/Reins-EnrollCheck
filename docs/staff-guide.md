# EnrollCheck staff guide

EnrollCheck reads a packet of documents and lists what's missing, expired, unsigned or doesn't match. Each issue
shows the page it comes from and the rule behind it. It never sends anything on its own: every email waits for a
person to approve it. Its findings help your review. They aren't legal advice, so check anything that looks wrong.

The examples below use a childcare enrollment packet. An employee onboarding packet works the same way, with its own
form and document types.

<!-- screenshot: sign-in page -->

## 1. Sign in

Open the link your administrator gave you and sign in with your name and password. If you're signed out, you'll see
only the sign-in page.

## 2. Upload a packet

<!-- screenshot: New packet page, with the form filled in and three documents added -->

1. Select **New packet**.
2. Choose the kind of packet, for example *Childcare enrollment*. The form changes to match it.
3. Fill in the short form (for example the child's name, date of birth and start date, and the parent's email).
   The email is where any request for missing documents will go.
4. Drag the documents onto the page, or select **Upload document**. PDF, TXT and MD files work, or one ZIP file.
   Scanned images and Word files don't. If a file can't be used, the page says why.
5. Optional: pick each document's type from the list. If you leave it blank, the review works it out.
6. Select **Start review**.

The page shows each step as it happens ("Reading the documents", "Checking", "Double-checking"). A review usually
takes a minute or two. You can leave the page and come back; the packet stays in the **Packets** list.

## 3. Read the findings

<!-- screenshot: Packet review page with a Missing and an Expired finding, the citation side panel open -->

Each finding is one row:

- **A status tag** and one sentence on what's wrong, for example *Missing: Physical examination statement is
  missing.* The tags are **Missing**, **Expired**, **Needs signature**, **Doesn't match**, **Needs review** and
  **Complete**.
- **Which document** it's about, or *Not in packet*.
- **The rule**: select the rule name to read the regulation passage in a side panel. The list stays where it was.
- **The evidence**: select it to open the document at that page, with the quoted text highlighted.
- **Second check**: *Double-checked* means a second automated check agreed with the finding. *Second check disagreed*
  means it didn't, and the finding becomes **Needs review**.

**Needs a human look.** Findings the review couldn't confirm are listed in their own group. Read them yourself before
acting on them.

**No valid citation.** A finding with a dashed border has no rule it can point to. Check it yourself, then select
**Mark as reviewed** if you agree. Until then it can't go into an email.

**A finding is wrong?** Select **Dismiss**, say why, and confirm. It stops counting, and the audit log records your
name and reason.

**Hidden details.** Dates of birth, Social Security numbers and health details are hidden by default, in findings and
in documents. A document that holds health details, such as an immunization record, opens fully hidden. To see a
value, select **Show date of birth** (or **Show SSN**, or **Show health details**) once the review has finished. It
hides again after 60 seconds or when you leave the page. Each time you show a value, and each time you open an
original file, your name goes into the audit log. If you spot personal details that weren't hidden, tell your
administrator.

**The review stopped?** The page says what happened. Select **Retry review** to run it again; the earlier attempt
stays in the list.

## 4. Approve or reject an email

<!-- screenshot: Approvals page with one request selected and its full preview -->

When documents are missing, EnrollCheck drafts a request to the parent or employee. It waits for you:

1. Open **Approvals**. Each waiting request shows who it's for, which packet it's about and how long it has waited.
   A badge appears when a request has waited too long, and again if it was passed to an administrator.
2. Select a request to read the full email exactly as it would go out.
3. Select **Approve and send**, or **Reject** and give a reason. You can also edit the text before approving.

In this version nothing is really emailed. Approved emails appear in the **Outbox**, labeled *simulated, not sent*.

## 5. Open the audit log

<!-- screenshot: Audit log page, filtered to decisions -->

On a packet's page, select **Audit log**. It lists every step of the review in order: what was read and checked, what
the second check said, and every decision a person made, with their name and the time. Use the filters to show only
decisions, and **Show technical details** on a row if your administrator asks for it. **Download** saves the full log.

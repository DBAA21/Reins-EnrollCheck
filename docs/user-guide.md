# EnrollCheck user guide

This guide is for the people who use EnrollCheck at a childcare program or in an HR team:

- **Part 1, Staff:** upload a packet, read the issues, approve document requests, check the audit log.
- **Part 2, Org admins:** everything in part 1, plus users, checklists, your own policies, requirements, settings
  and the model connection.
- **Appendix, Platform admins:** organizations and installed checklists.

EnrollCheck reads a packet of documents and lists what's missing, expired, late, unsigned or doesn't match. Each issue
shows where it comes from and the rule behind it. It never contacts anyone on its own: every email waits for a person
to approve it, and in this version approved emails are only saved, not emailed. Its issues help your review. They
aren't legal advice, so check anything that looks wrong.

The examples use a childcare enrollment packet. An employee onboarding packet works the same way, with its own form
and document types.

<!-- screenshot: sign-in page -->

## Part 1: Staff

### 1. Sign in and find your way

1. Open the link your Org admin gave you.
2. Enter your **Email** and **Password**, then select **Sign in**.

After you sign in, the top bar shows:

- **Packets**, **New packet**, **Approvals** and **Outbox**. Org admins also see **Admin**.
- The checklist of the packet you're looking at, or *All checklists*.
- Your name and your organization's name, and **Sign out**.

You only ever see your own organization's packets, approvals and audit logs.

Good to know:

- After 30 minutes without activity you're signed out. The sign-in page then says *You were signed out after a period
  of inactivity.* Sign in again to continue.
- After 5 wrong passwords in 15 minutes, sign-in is paused: *Too many sign-in attempts. Wait 15 minutes, then try
  again.*
- Forgot your password? Ask your Org admin. EnrollCheck doesn't email anyone yet.

### 2. The Packets list

**Packets** is your home page. Each row shows the **Applicant**, the **Checklist**, the **Status**, **Who has to act**
and when it was **Uploaded**. Times are in your organization's time zone.

| Status | What it means |
| --- | --- |
| Uploaded | The documents are in; the review hasn't started yet |
| Reviewing | The review is running |
| Needs approval | A document request is waiting for a person to approve or reject it |
| Done | Nothing is waiting |
| Review stopped | The review didn't finish. Open the packet and select **Try again** |

Select an applicant's name to open the packet.

### 3. Upload a packet

<!-- screenshot: New packet page, with the form filled in and documents added -->

1. Select **New packet**.
2. **1. Choose the checklist**, for example *Childcare enrollment (Massachusetts)*. You only see the checklists your
   Org admin turned on.
3. **2. About the applicant**: fill in the short form. For childcare: the child's name and date of birth, the first
   day of enrollment, and the parent or guardian's name and email. Any request for missing documents goes to that
   email.
4. **3. Add the documents**: drag the files onto the page, or select **Drag files here, or choose files**.
   - PDF, TXT and MD files work, or one ZIP file. Scanned images and Word files don't.
   - If a file can't be used, the page says why.
   - Optional: pick each document's type. If you leave **Let the review decide**, the review works it out.
5. Select **Start review**.

The page shows each step as it happens: *Reading documents*, *Looking up the rules*, *Checking requirements*,
*Double-checking issues*, *Preparing document requests*, with the time so far. You can leave the page. The packet stays
in the Packets list.

If something is missing from the form, a box at the top lists what to fix. Select a line to jump to that field.

### 4. Read the issues

<!-- screenshot: Packet review page with a Missing and an Expired issue, the citation side panel open -->

The packet page shows:

- The applicant's name, *Checked against:* the checklist, and *As of* the date the review used (today in your
  organization's time zone).
- **Who has to act**: for example *Family needs to provide 2 documents* (red) or *You need to decide on 1 issue*
  (yellow). *Complete* means nothing is open.
- A note when document requests wait, with a link **Review in Approvals**.
- Three tabs: **Issues**, **Requirements** and **Documents**.

**Issues tab.** Issues are grouped by document. Issues about a document that isn't in the packet are under one
*Not in packet* heading. When two requirements ask for the same missing document (for example the checklist and
your organization's own requirement), it is one issue with both rules, and the who-has-to-act line counts it once.
Each issue has:

- **A status tag** and one sentence on what's wrong, for example *Missing: Physical examination statement is
  missing.*

  | Tag | Meaning | Who acts |
  | --- | --- | --- |
  | Missing | A required document isn't in the packet | The family or employee |
  | Expired | A document is too old | The family or employee |
  | Needs signature | A signature is missing | The family or employee |
  | Doesn't match | Two documents or fields disagree | You |
  | Late | Something was done after its deadline | You |
  | Needs review | The automated checks don't agree; a person decides | You |

- **The rule behind it**, labeled by source:
  - **Regulation:** a passage from the shared rules, for example a state regulation.
  - **Your policy:** a passage from your organization's own policy documents (see Knowledge and Requirements in part
    2).

  Select the rule name to read the passage in a side panel. The list stays where it was. The panel opens on a short
  excerpt; select **Show the whole section** to read all of it (and **Show less** to go back). The panel also says
  *Why this applies*.
- **The evidence**: what the review found and where, for example *Page 1 of Immunization record: "..."*. Select the
  page link to open the document there (see section 5). *Looked in: ...* lists the documents that were searched.
- **The second check**: an automated second check looks at every issue.
  - *Double-checked*: the second check agreed.
  - *Not double-checked yet*: the second check hasn't run on it.
  - *Second check still disagrees*: see "Needs a human look" below.

**Needs a human look.** Issues the second check still disagrees with are listed in their own group at the top, with
the tag *Needs review* and what the second check said. Decide yourself before acting on them.

**No valid citation.** An issue with a dashed border and the tag *No valid citation* has no rule it can point to.
Check it yourself, then select **Mark as reviewed** (you can add a note). Your name goes into the audit log.

**An issue is wrong?** Once the review has finished, select **Dismiss issue**, write why, and select **Dismiss
issue** again. It stops counting for this packet and moves under **Dismissed**. Your name and reason go into the audit
log.

**Requirements tab.** Every requirement of the checklist with its status: *Complete*, the worst issue's tag, or *Not
checked*. Requirements that don't apply to this packet are under **Not applicable**. Requirements your organization
added (ID *ORG-1*, *ORG-2*, ...) appear here too.

**Documents tab.** Each document with its type, file name, page count and status, and the applicant's details from the
form. Select a document's name to open it in the document viewer.

**Hidden details.** Dates of birth, Social Security numbers and health details (for example immunization dates) are
hidden by default, in issues, documents and the applicant's details. To see one, select **Show date of birth** (or
**Show SSN**, or **Show health details**). It hides again after 60 seconds or when you leave the page. Each time you
show a value, your name goes into the audit log. If you spot personal details that weren't hidden, tell your Org
admin.

**The review stopped?** The page says what happened and *Your documents are saved.* Select **Try again** to run the
review again.

### 5. The document viewer

<!-- screenshot: document viewer with a highlighted quote -->

Select a page link in an issue's evidence, or a document's name on the **Documents** tab. From an issue the viewer
opens that document at that page with the quote highlighted; from the Documents tab it opens at page 1:

- At the top: **Back to** the applicant, the document's name, its file name and page count.
- A note *Highlighted: ...* names the issue, with a link **Back to the issue**. The quoted text is highlighted.
- **Previous page** and **Next page** move through the document.
- Hidden details are hidden here too, each with its own **Show ...** button.
- **Download original** saves the uploaded file. It appears once the review has finished, and each download is
  recorded in the audit log with your name.

### 6. Approvals: approve, edit or reject a document request

<!-- screenshot: Approvals page with one request selected -->

When documents are missing or need fixing, EnrollCheck drafts a **document request**: an email to the family or the
employee. It waits for a person.

1. Select **Approvals**. There are three tabs: **Waiting for approval**, **Escalated** and **Rejected**.
2. Each row shows the applicant, who the request is to, and how long it has waited. Select a row to read the request
   exactly as it would go out: To, Subject, the text, and the issues it is based on.
3. Then choose one:
   - **Approve**: the request is saved to the outbox.
   - **Edit draft**: change the text, then select **Approve edited version** (or **Cancel editing**). The audit log
     records that you edited it.
   - **Reject**: write a reason, then select **Reject**. Nothing is saved to the outbox.

Every decision records your name and the time.

**Approval reminders and escalation.** If nobody decides, EnrollCheck adds an approval reminder. The request then shows
a tag such as *Approval reminder 1 of 2*, and *Escalates at* a time. After the last reminder it is **escalated**: it
moves to the **Escalated** tab with the note *No decision after 2 approval reminders. An admin needs to decide.*
EnrollCheck also leaves a notice for your Org admins and your organization's escalation contact. An escalation never
approves anything. Only an Org admin can decide an escalated request: an Org admin sees **Edit draft**, **Reject**
and **Approve** on it, the same as on a waiting request; staff see the request without those buttons. Your platform
operator sets the timing.

### 7. Outbox

**Outbox** lists every approved document request, newest first, with *Saved* and the time. The page says
*EnrollCheck doesn't email anyone yet. Approved document requests are saved here so you can check them.* Select one to
read it, with who approved it and when, and *Edited before approval by ...* if someone changed the text.

### 8. The audit log

<!-- screenshot: Audit log page, filtered to decisions -->

On a packet's page, select **Open audit log**. It lists every step of the review in order, grouped by day in your
organization's time zone: what was read and checked, what the second check said, every reminder and escalation, and
every decision a person made, with their name and the time.

- **Show**: the log opens on *Issues and decisions* (the review's start and end, the issues, the second check, the
  document requests, and every decision and problem). Pick *All events* to see every step, or *Automated review*,
  *Second check*, *Approvals*, *Decisions* or *Problems*.
- **Show newest first** / **Show oldest first** flips the order.
- **Show technical details** on a row opens its raw data. Use it if your Org admin or support asks.
- **Download raw log** saves the whole log as a file.

## Part 2: Org admins

Org admins do everything staff do. They also see **Admin** in the top bar. It has six screens: **Users**,
**Checklists**, **Knowledge**, **Requirements**, **Settings** and **Model connection**. Staff never see these screens.
Changes apply right away and end in a short confirmation message.

### 9. Users

<!-- screenshot: Users table -->

The table shows each person's **Name**, **Role** (*Staff* or *Org admin*), **Status** and when they **Last signed
in**.

- **Add user**: enter the Name, Email, Role and an **Initial password** (at least 12 characters). Select **Add user**.
  Share the password with them in person. EnrollCheck doesn't email anyone yet.
- **Edit** on a row: change the name or the role, or set **Status** to *Disabled*. A disabled user can't sign in.
  Their past decisions stay in the audit log. Select **Save changes**.
- You can't disable or demote your own account. Ask another Org admin.

### 10. Checklists

A checklist is the set of requirements a packet is checked against, for example *Childcare enrollment
(Massachusetts)* or *Employee onboarding (Massachusetts)*. Your platform admin installs them. You choose which ones
your organization uses.

- Each checklist shows *On* or *Off*. Select **Turn on** or **Turn off**.
- Turning one off asks first. Staff then can't start new packets with it. Existing packets, approvals and audit logs
  stay.
- If every checklist is off, New packet says *No checklists are turned on*.

### 11. Knowledge: your own policy documents

<!-- screenshot: Knowledge screen with one document Ready -->

Add your own policies, handbooks and templates here. Reviews with that checklist can cite them as **Your policy**.
Only your organization can use them. Another organization never sees them, and they never change the shared
regulations.

1. Find the checklist (only checklists that are on are listed) and select **Add policy documents**.
2. Drag in PDF, TXT or MD files and select **Add documents**.
3. EnrollCheck reads and indexes them in the background. You can leave the page. The list updates by itself.

| Status | What it means |
| --- | --- |
| Waiting to index | In the queue |
| Indexing | Being read now |
| Ready · 18 passages | In use. New reviews can cite its passages |
| Couldn't index | Something went wrong; the reason is shown below it. Remove it and add a fixed file |

A document is split into passages at its headings, so clear headings ("Emergency contacts", "Physician's report") make
clear citations.

**Remove** takes a document out of use. New reviews stop using it right away; earlier issues keep their citations in
the audit log. If one of your requirement changes cites the document, EnrollCheck refuses and names the change, for
example *ORG-1*. Undo or remove that change in **Requirements** first.

A review uses the policy documents that were Ready when the packet was uploaded. Changes after that apply to the next
review, or to **Try again**.

### 12. Requirements: add or tighten, never loosen

<!-- screenshot: Requirements screen with ORG-1 and a stricter DC-02 -->

This screen lists each checklist's requirements (for checklists that are on). Each requirement says whether it is
*From the checklist* or *Added by your organization*, and which document it is about.

Your organization can make two kinds of change. Each one must cite a passage from one of your own **Ready** policy
documents, so add the policy in Knowledge first.

**Add a requirement.** Select **Add a requirement** next to the checklist's name.

1. **Description**: one line, for example *Emergency contacts on file: two contacts who aren't the child's parents*
   (at most 200 characters).
2. **Document type**: the kind of document that must then be on file.
3. **Your policy passage**: the passage this rule comes from.
4. Select **Add requirement**.

It gets the next ID: *ORG-1*, *ORG-2*, ... From now on every new review checks that a document of that type is in the
packet. If it isn't, staff see a *Missing* issue that cites **Your policy**. **Remove** stops it for new reviews; IDs
are never reused. You can add up to 25 per checklist.

**Make a requirement stricter.** A check with a time limit (how long a document stays valid, or a deadline) has
**Make stricter**. Enter a lower number than the checklist allows (the dialog says *The checklist allows 12 months.
Enter a lower number.*), choose your policy passage, and select **Make stricter**. The check then reads, for example,
*No older than 6 months (checklist: 12 months) · Based on your policy*. Issues from that check cite both the
regulation and your policy. **Undo** brings back the checklist's own value.

**Why you can't loosen a requirement.** The checklist reflects the rules every organization must follow, such as state
regulations. Your organization can ask for more, never for less. So you can't remove a checklist requirement, raise a
limit, or turn a check off. If the checklist itself later becomes stricter than your change, the stricter value wins.

Changes apply to reviews started after you save them. A packet keeps the requirements it was reviewed with.

### 13. Settings

<!-- screenshot: Settings form -->

One form; select **Save settings** at the end.

- **Organization name**: shown in everyone's top bar. Two organizations can't have the same name.
- **Email sender name**: the name document requests should come from. *Note: in this version the sender name is
  saved but not used yet. Saved requests in the outbox don't show it.*
- **Escalation contact** (Name and Email): a person who gets the notice when a document request is escalated,
  together with your Org admins. If this person isn't an Org admin, the notice tells them to ask an Org admin to open
  Approvals. Leave both empty for Org admins only.
- **Time zone**: every time in EnrollCheck follows it: the packet list, approvals, the outbox and the audit log. It
  also sets "today" for the *As of* date of each review, so a deadline or an expiry is judged by your own calendar.
  The list has the US time zones.

### 14. Model connection

EnrollCheck uses an AI model for two parts of the review: the **Reviewer** (reads the documents and proposes issues)
and the **Second check** (checks each issue). By default both use the platform's model; the card then says *Uses the
platform default*.

If your organization runs its own model, select **Connect your own model** for that part:

1. **Provider**: *Anthropic* or *OpenAI-compatible* (most self-hosted model servers).
2. For OpenAI-compatible: the **Base URL** (must start with https://).
3. **Model ID** and **API key**.
4. Select **Test connection**. It must pass (*The model answered a tool call and returned valid JSON.*) before you can
   save.
5. Select **Save connection**.

The key is stored encrypted and is never shown again, not even to you; the card only says *API key saved*. **Edit**
changes the connection (leave the key empty to keep it, unless you change the provider or the address). **Use the
platform default** deletes your connection and its key. Your packets go only to the model shown on this screen. The
audit log records which model handled each step.

Addresses on a private network are refused unless your platform operator allows them.

### 15. Usage

EnrollCheck counts your organization's reviews and model calls per month, in your time zone. There is no Usage screen
in this version; ask your platform operator for the numbers.

## Appendix: Platform admins

The platform admin runs the EnrollCheck installation. They don't belong to an organization, and they can't open any
organization's packets, issues, approvals, audit logs or policy documents.

After sign-in, a platform admin sees **Organizations**:

- A table of every organization: **Name**, **Users** (a count), **Checklists on** and **Created**. Rows aren't links.
- **Create organization**: enter the **Organization name** and its **First Org admin** (Name, Email, Initial password
  of at least 12 characters), then select **Create organization**. That person signs in and adds everyone else. A new
  organization starts in the platform's default time zone; its Org admin can change it in Settings.
- **Installed checklists**: each checklist with its version, its number of regulation passages and its status:
  *Ready*, *Ingesting*, *Not ingested* or *Couldn't ingest*. Shared regulations are loaded outside the web app, by the
  operator. When the installation keeps its regulations in the graph database, a checklist that isn't Ready can't
  run reviews: its packets end with *Review stopped*.

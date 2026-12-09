import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";

// WCAG 2.1 A and AA rules on every page and on the states that open over a page (DESIGN.md Accessibility).
async function expectNoViolations(page: Page, name: string) {
  const results = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"]).analyze();
  const summary = results.violations.map((v) => `${v.id} (${v.impact}): ${v.nodes.length} × ${v.nodes[0]?.target.join(" ")}`);
  expect(summary, `${name}: axe violations`).toEqual([]);
}

const pages: [string, string, string][] = [
  ["Packets", "/", "Packets"],
  ["New packet", "/new", "New packet"],
  ["Packet review", "/packets/pk-1001", "Avery Sample"],
  ["Packet review, stopped", "/packets/pk-1003", "Riley Placeholder"],
  ["Approvals", "/approvals", "Approvals"],
  ["Audit log", "/packets/pk-1001/audit", "Audit log"],
  ["Design", "/design", "Design system"],
  ["Not found", "/nowhere", "This page doesn't exist"],
];

for (const [name, path, heading] of pages) {
  test(`${name} has no axe violations`, async ({ page }) => {
    await page.goto(path);
    await expect(page.getByRole("heading", { level: 1, name: heading })).toBeVisible();
    await expectNoViolations(page, name);
  });
}

test("Packet review: requirements tab, documents tab and citation panel", async ({ page }) => {
  await page.goto("/packets/pk-1001");
  await page.getByRole("tab", { name: /Requirements/ }).click();
  await expectNoViolations(page, "requirements tab");
  await page.getByRole("tab", { name: /Documents/ }).click();
  await expectNoViolations(page, "documents tab");
  await page.getByRole("tab", { name: /Issues/ }).click();
  await page.getByRole("button", { name: "Physical exam on file" }).click();
  await expect(page.getByRole("complementary").getByRole("heading", { name: "Physical exam on file" })).toBeVisible();
  await expectNoViolations(page, "citation panel");
});

test("Approvals: reject dialog with a missing reason", async ({ page }) => {
  await page.goto("/approvals");
  await page.getByRole("button", { name: "Reject" }).click();
  await page.getByRole("dialog").getByRole("button", { name: "Reject" }).click();
  await expect(page.getByText("Write a reason before rejecting.")).toBeVisible();
  await expectNoViolations(page, "reject dialog");
});

test("New packet: form with validation errors", async ({ page }) => {
  await page.goto("/new");
  await page.getByRole("radio", { name: /Childcare/ }).click();
  await page.getByRole("button", { name: "Start review" }).click();
  await expect(page.getByRole("alert")).toBeVisible();
  await expectNoViolations(page, "new packet errors");
});

test("Masked values: revealed, then masked again on leaving the view", async ({ page }) => {
  await page.goto("/packets/pk-1001");
  await page.getByRole("tab", { name: /Documents/ }).click();
  await page.getByRole("button", { name: "Show date of birth" }).click();
  await expect(page.getByText("03/14/2023")).toBeVisible();
  await page.getByRole("tab", { name: /Issues/ }).click();
  await page.getByRole("tab", { name: /Documents/ }).click();
  await expect(page.getByText("03/14/2023")).toHaveCount(0);
  await expect(page.getByRole("button", { name: "Show date of birth" })).toBeVisible();
});

test("Reduced motion and touch sizes", async ({ browser }) => {
  const context = await browser.newContext({ reducedMotion: "reduce", hasTouch: true, viewport: { width: 820, height: 1180 } });
  const page = await context.newPage();
  await page.goto("http://127.0.0.1:4173/approvals");
  await expectNoViolations(page, "approvals on a tablet");
  await context.close();
});

// DESIGN.md pattern k and UI-13, UI-15: each role sees only its own navigation and screens. Mock mode picks the
// signed-in person with ?as=.
const mainNav = (page: Page) => page.getByRole("navigation", { name: "Main" }).getByRole("link");

test("Staff: packet screens only, organization in the header", async ({ page }) => {
  await page.goto("/?as=staff");
  await expect(page.getByRole("heading", { level: 1, name: "Packets" })).toBeVisible();
  await expect(mainNav(page)).toHaveText(["Packets", "New packet", "Approvals", "Outbox"]);
  await expect(page.getByRole("banner").getByText("Maple Grove Services").filter({ visible: true })).toBeVisible();
  await expectNoViolations(page, "staff packets");
});

test("Org admin: packet screens, organization in the header", async ({ page }) => {
  await page.goto("/?as=org-admin");
  await expect(mainNav(page)).toHaveText(["Packets", "New packet", "Approvals", "Outbox", "Admin"]);
  await expect(page.getByRole("banner").getByText("Jordan Lee").filter({ visible: true })).toBeVisible();
});

test("Platform admin: Organizations only, packet screens are Not found", async ({ page }) => {
  await page.goto("/?as=platform-admin");
  await expect(page.getByRole("heading", { level: 1, name: "Organizations" })).toBeVisible();
  await expect(mainNav(page)).toHaveText(["Organizations"]);
  await expect(page.getByRole("banner").getByText("Platform admin").filter({ visible: true })).toBeVisible();
  await expectNoViolations(page, "organizations");
  for (const path of ["/approvals", "/new", "/outbox", "/admin/users", "/packets/pk-1001", "/packets/pk-1001/audit"]) {
    await page.goto(path);
    await expect(page.getByRole("heading", { level: 1, name: "This page doesn't exist" }), path).toBeVisible();
  }
});

test("Sign in: signed-out page, wrong password, then the asked-for page", async ({ page }) => {
  await page.goto("/approvals?as=signed-out");
  await expect(page.getByRole("heading", { level: 1, name: "Sign in" })).toBeVisible();
  await expect(page.getByRole("navigation", { name: "Main" })).toHaveCount(0);
  await expectNoViolations(page, "sign in");
  await page.getByLabel("Email").fill("sam.rivera@example.org");
  await page.getByLabel("Password").fill("wrong");
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page.getByRole("alert")).toContainText("don't match");
  await expect(page.getByLabel("Email")).toHaveValue("sam.rivera@example.org");
  await expectNoViolations(page, "sign in error");
  await page.getByLabel("Password").fill("any-password");
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page.getByRole("heading", { level: 1, name: "Approvals" })).toBeVisible();
});

// Frontend slice F2 (DESIGN.md patterns b, d and l).
test("Staff: admin screens are Not found", async ({ page }) => {
  await page.goto("/?as=staff");
  for (const path of ["/admin", "/admin/users", "/admin/checklists", "/admin/knowledge", "/admin/requirements", "/admin/settings", "/admin/model-connection"]) {
    await page.goto(path);
    await expect(page.getByRole("heading", { level: 1, name: "This page doesn't exist" }), path).toBeVisible();
  }
});

test("Outbox: saved document requests, read-only", async ({ page }) => {
  await page.goto("/outbox?as=staff");
  await expect(page.getByRole("heading", { level: 1, name: "Outbox" })).toBeVisible();
  await expect(page.getByText("EnrollCheck doesn't email anyone yet.")).toBeVisible();
  await expect(page.getByRole("button", { name: "Approve" })).toHaveCount(0);
  await expectNoViolations(page, "outbox");
});

test("Approvals: edit the draft, then approve the edited version", async ({ page }) => {
  await page.goto("/approvals?as=staff");
  await page.getByRole("button", { name: "Edit draft" }).click();
  const text = page.getByLabel("Email text");
  await text.fill("");
  await page.getByRole("button", { name: "Approve edited version" }).click();
  await expect(page.getByText("Write the email text before approving.")).toBeVisible();
  await expectNoViolations(page, "edit draft error");
  await text.fill("Hello, one corrected sentence from staff.");
  await page.getByRole("button", { name: "Approve edited version" }).click();
  await expect(page.getByText("Approved. Your edited version was saved to the outbox.").first()).toBeVisible();
  await page.getByRole("link", { name: "Outbox" }).click();
  await expect(page.getByText("Hello, one corrected sentence from staff.")).toBeVisible();
  await expect(page.getByText(/Edited before approval by Sam Rivera/)).toBeVisible();
});

test("Packet review: dismiss an issue with a reason", async ({ page }) => {
  await page.goto("/packets/pk-1001?as=staff");
  await expect(page.getByRole("button", { name: "Dismiss issue" }).first()).toBeVisible();
  const before = await page.getByRole("button", { name: "Dismiss issue" }).count();
  await page.getByRole("button", { name: "Dismiss issue" }).first().click();
  const dialog = page.getByRole("dialog");
  await dialog.getByRole("button", { name: "Dismiss issue" }).click();
  await expect(dialog.getByText("Write why this issue is wrong before dismissing it.")).toBeVisible();
  await expectNoViolations(page, "dismiss dialog");
  await dialog.getByLabel("Why is this issue wrong? (required)").fill("The form was signed on the back page.");
  await dialog.getByRole("button", { name: "Dismiss issue" }).click();
  await expect(page.getByText("Dismissed (1)")).toBeVisible();
  await expect(page.getByRole("button", { name: "Dismiss issue" })).toHaveCount(before - 1);
  await page.getByText("Dismissed (1)").click();
  await expect(page.getByText("Dismissed by Sam Rivera: The form was signed on the back page.")).toBeVisible();
});

test("Admin → Users: list, add with errors, own account protected", async ({ page }) => {
  await page.goto("/admin?as=org-admin");
  await expect(page.getByRole("heading", { level: 2, name: "Users" })).toBeVisible();
  await expect(page.getByRole("cell", { name: /^Jordan Lee \(you\)/ })).toBeVisible();
  await expectNoViolations(page, "users");
  await page.getByRole("button", { name: "Add user" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByRole("button", { name: "Add user" }).click();
  await expect(dialog.getByText("Enter a name.")).toBeVisible();
  await expect(dialog.getByText("Use at least 12 characters.")).toBeVisible();
  await expectNoViolations(page, "add user errors");
  await dialog.getByLabel("Name").fill("Robin Test");
  await dialog.getByLabel("Email").fill("sam.rivera@example.org");
  await dialog.getByLabel("Initial password").fill("a-long-enough-password");
  await dialog.getByRole("button", { name: "Add user" }).click();
  await expect(dialog.getByRole("alert")).toContainText("already uses this email");
  await dialog.getByLabel("Email").fill("robin.test@example.org");
  await dialog.getByRole("button", { name: "Add user" }).click();
  await expect(page.getByRole("cell", { name: /^Robin Test/ })).toBeVisible();
  await page.getByRole("button", { name: "Edit Jordan Lee" }).click();
  await expect(page.getByRole("dialog").getByText("You can't disable or demote your own account.")).toBeVisible();
  await expect(page.getByRole("dialog").getByRole("radio")).toHaveCount(0);
});

test("Admin → Checklists: turn one off, and New packet stops offering it", async ({ page }) => {
  await page.goto("/admin/checklists?as=org-admin");
  await expect(page.getByRole("heading", { level: 2, name: "Checklists" })).toBeVisible();
  await expectNoViolations(page, "checklists");
  await page.getByRole("button", { name: /^Turn off Childcare/ }).click();
  await expectNoViolations(page, "turn off dialog");
  await page.getByRole("dialog").getByRole("button", { name: "Turn off" }).click();
  await expect(page.getByRole("button", { name: /^Turn on Childcare/ })).toBeVisible();
  await page.getByRole("link", { name: "New packet" }).click();
  await expect(page.getByRole("radio", { name: /Childcare/ })).toHaveCount(0);
  await expect(page.getByRole("radio", { name: /onboarding/i })).toHaveCount(1);
});

// Frontend slice F3 (DESIGN.md patterns c and l, UI-14, KL-01, KL-02, AC-03).
test("Citations say Regulation or Your policy", async ({ page }) => {
  await page.goto("/packets/pk-1001?as=staff");
  await expect(page.getByText("Regulation:").first()).toBeVisible();
  await expect(page.getByText("Your policy:")).toBeVisible();
  await page.getByRole("button", { name: "Health records in the staff handbook" }).click();
  const panel = page.getByRole("complementary");
  await expect(panel.getByText("Your policy", { exact: true })).toBeVisible();
  await expect(panel.getByText("Source: staff-handbook-2026.pdf")).toBeVisible();
  await expect(panel.getByRole("link", { name: /Open full regulation/ })).toHaveCount(0);
  await expectNoViolations(page, "policy citation panel");
});

test("Admin → Knowledge: add, index in the background, fail, remove", async ({ page }) => {
  await page.goto("/admin/knowledge?as=org-admin");
  await expect(page.getByRole("heading", { level: 2, name: "Knowledge" })).toBeVisible();
  await expect(page.getByText("Couldn't index")).toBeVisible();
  await expectNoViolations(page, "knowledge");
  await page.getByRole("button", { name: "Add policy documents to Employee onboarding (Massachusetts)" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByRole("button", { name: "Add documents" }).click();
  await expect(dialog.getByRole("alert")).toContainText("Add at least one document.");
  await expectNoViolations(page, "add policy documents");
  await dialog.locator('input[type="file"]').setInputFiles([
    { name: "new-hire-checklist.md", mimeType: "text/markdown", buffer: Buffer.from("# Checklist\n".repeat(400)) },
  ]);
  await dialog.getByRole("button", { name: "Add documents" }).click();
  const group = page.getByRole("region", { name: "Employee onboarding (Massachusetts)" });
  await expect(group.getByText("new-hire-checklist.md")).toBeVisible();
  await expect(group.getByText(/Waiting to index|Indexing/)).toBeVisible();
  await expect(group.getByText(/Ready · \d+ passages?/)).toBeVisible({ timeout: 15_000 });
  await page.getByRole("button", { name: "Remove scanned-intake-form.pdf" }).click();
  await page.getByRole("dialog").getByRole("button", { name: "Remove" }).click();
  await expect(page.getByText("Removed scanned-intake-form.pdf.").first()).toBeVisible();
  await expect(page.getByRole("region", { name: "Childcare enrollment (Massachusetts)" }).getByText("scanned-intake-form.pdf")).toHaveCount(0);
});

test("Organizations: list, installed checklists, create one", async ({ page }) => {
  await page.goto("/?as=platform-admin");
  await expect(page.getByRole("cell", { name: "Harbor Point Learning" })).toBeVisible();
  await expect(page.getByRole("heading", { level: 2, name: "Installed checklists" })).toBeVisible();
  await expect(page.getByRole("link", { name: "Maple Grove Services" })).toHaveAttribute("href", "/organizations/org-0001");
  await expectNoViolations(page, "organizations list");
  await page.getByRole("button", { name: "Create organization" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByRole("button", { name: "Create organization" }).click();
  await expect(dialog.getByText("Enter the organization's name.")).toBeVisible();
  await expectNoViolations(page, "create organization errors");
  await dialog.getByLabel("Organization name").fill("Harbor Point Learning");
  await dialog.getByLabel("Name", { exact: true }).fill("Alex Kim");
  await dialog.getByLabel("Email").fill("alex.kim@example.org");
  await dialog.getByLabel("Initial password").fill("a-long-enough-password");
  await dialog.getByRole("button", { name: "Create organization" }).click();
  await expect(dialog.getByRole("alert")).toContainText("already exists");
  await dialog.getByLabel("Organization name").fill("Riverside Family Center");
  await dialog.getByRole("button", { name: "Create organization" }).click();
  await expect(page.getByRole("cell", { name: "Riverside Family Center" })).toBeVisible();
});

// DESIGN.md pattern l "Organization page" (TI-07, DR-15, DR-16).
test("Organization page: counts and usage, deletion that stops, Try again, deleted", async ({ page }) => {
  test.setTimeout(60_000);
  await page.goto("/?as=platform-admin");
  await page.getByRole("link", { name: "Maple Grove Services" }).click();
  await expect(page.getByRole("heading", { level: 1, name: "Maple Grove Services" })).toBeVisible();
  await expect(page.getByRole("heading", { level: 2, name: "Usage" })).toBeVisible();
  await expect(page.getByRole("cell", { name: "1,284,300" })).toBeVisible();
  await expectNoViolations(page, "organization page");

  await page.goto("/organizations/org-0003");
  await expect(page.getByRole("heading", { level: 1, name: "Northfield Staffing Co." })).toBeVisible();
  await page.getByRole("button", { name: "Delete organization" }).click();
  const dialog = page.getByRole("dialog", { name: "Delete Northfield Staffing Co.?" });
  await dialog.getByLabel("Type the organization's name to confirm").fill("northfield staffing co.");
  await dialog.getByRole("button", { name: "Delete organization" }).click();
  await expect(dialog.getByText("Type the organization's name exactly as it is shown.")).toBeVisible();
  await expectNoViolations(page, "delete organization error");
  await dialog.getByLabel("Type the organization's name to confirm").fill("Northfield Staffing Co.");
  await dialog.getByRole("button", { name: "Delete organization" }).click();
  await expect(page.getByText("Deleting this organization")).toBeVisible();
  await expectNoViolations(page, "deletion running");

  await page.getByRole("link", { name: "Back to Organizations" }).click();
  await expect(page.getByText("Deleting", { exact: true })).toBeVisible();
  await page.getByRole("link", { name: "Northfield Staffing Co." }).click();
  await expect(page.getByText("The deletion stopped")).toBeVisible({ timeout: 20_000 });
  await expect(page.getByText("The organization's files could not be deleted.")).toBeVisible();
  await expectNoViolations(page, "deletion stopped");
  await page.getByRole("button", { name: "Try again" }).click();
  await expect(page.getByText("Northfield Staffing Co. was deleted.")).toBeVisible({ timeout: 25_000 });
  await expect(page.getByText(/^Removed [\d,]+ records, 312 graph nodes and 18 files\.$/)).toBeVisible();
  await page.getByRole("link", { name: "Back to Organizations" }).last().click();
  await expect(page.getByRole("link", { name: "Harbor Point Learning" })).toBeVisible();
  await expect(page.getByRole("link", { name: "Northfield Staffing Co." })).toHaveCount(0);
  await page.goto("/organizations/org-0003");
  await expect(page.getByRole("heading", { name: "This page doesn't exist" })).toBeVisible();
});

// Frontend slice F4 (DESIGN.md patterns l and m, KL-04, KL-05, LM-03, LM-06, LM-07).
test("Document viewer: opened from an issue, highlight, masked value, pages", async ({ page }) => {
  await page.goto("/packets/pk-1001?as=staff");
  await expect(page.getByRole("link", { name: "Page 1 of Physical examination statement" }).first()).toBeVisible();
  await page.goto("/packets/pk-1001/documents/d3?page=1&issue=f-1");
  await expect(page.getByRole("heading", { level: 1, name: "Physical examination statement" })).toBeVisible();
  await expect(page.getByText("Highlighted: The physical exam is more than 12 months old.")).toBeVisible();
  await expect(page.locator("mark", { hasText: "Date of exam: 02/21/2025" })).toBeVisible();
  await expect(page.getByText("03/41/2023")).toHaveCount(0);
  await expect(page.getByRole("button", { name: "Show date of birth" })).toBeVisible();
  await expectNoViolations(page, "document viewer");
  await page.getByRole("button", { name: "Next page" }).click();
  await expect(page.getByText("Page 2 of 2")).toBeVisible();
  await expect(page.getByText("Practitioner signature: Dr. Sample")).toBeVisible();
  await expect(page.getByRole("button", { name: "Next page" })).toBeDisabled();
});

test("Admin → Requirements: never looser, stricter with a policy, undo, add", async ({ page }) => {
  await page.goto("/admin/requirements?as=org-admin");
  await expect(page.getByRole("heading", { level: 2, name: "Requirements" })).toBeVisible();
  await expectNoViolations(page, "requirements");
  await page.getByRole("button", { name: "Make DC-02 stricter" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel("Valid for (months)").fill("12");
  await dialog.getByRole("button", { name: "Make stricter" }).click();
  await expect(dialog.getByText("Enter a number lower than 12. Organizations can only make requirements stricter.")).toBeVisible();
  await expect(dialog.getByText("Choose the policy passage this change is based on.")).toBeVisible();
  await expectNoViolations(page, "make stricter errors");
  await dialog.getByLabel("Valid for (months)").fill("6");
  await dialog.getByLabel("Your policy passage").selectOption({ label: "Staff handbook 3.4 Annual updates (staff-handbook-2026.pdf)" });
  await dialog.getByRole("button", { name: "Make stricter" }).click();
  await expect(page.getByText("Exam within the last 6 months")).toBeVisible();
  await expect(page.getByText("(checklist: 12 months) · Based on your policy")).toBeVisible();
  await page.getByRole("button", { name: "Undo the stricter DC-02" }).click();
  await page.getByRole("dialog").getByRole("button", { name: "Undo" }).click();
  await expect(page.getByText("Exam within the last 12 months")).toBeVisible();
  await page.getByRole("button", { name: "Add a requirement to Childcare enrollment (Massachusetts)" }).click();
  const add = page.getByRole("dialog");
  await add.getByLabel("Description").fill("Second emergency contact form on file");
  await add.getByLabel("Document type").selectOption({ index: 1 });
  await add.getByLabel("Your policy passage").selectOption({ label: "Illness policy 2 Contacts (illness-and-exclusion-policy.md)" });
  await add.getByRole("button", { name: "Add requirement" }).click();
  await expect(page.getByText("ORG-1 · Second emergency contact form on file")).toBeVisible();
  await expect(page.getByText(/Added by your organization/)).toBeVisible();
});

test("Admin → Settings: validation, then saved", async ({ page }) => {
  await page.goto("/admin/settings?as=org-admin");
  await expect(page.getByRole("heading", { level: 2, name: "Settings" })).toBeVisible();
  await expectNoViolations(page, "settings");
  await page.getByLabel("Organization name").fill("");
  await page.getByRole("button", { name: "Save settings" }).click();
  await expect(page.getByText("Enter the organization's name.")).toBeVisible();
  await expect(page.getByLabel("Organization name")).toBeFocused();
  await page.getByLabel("Organization name").fill("Maple Grove Family Services");
  await page.getByLabel("Time zone").selectOption("America/Chicago");
  await page.getByRole("button", { name: "Save settings" }).click();
  await expect(page.getByText("Settings saved.").first()).toBeVisible();
});

test("Admin → Model connection: test first, a failing model, then saved; key never shown", async ({ page }) => {
  await page.goto("/admin/model-connection?as=org-admin");
  await expect(page.getByText(/Uses the platform default: Anthropic/)).toBeVisible();
  await expect(page.getByText("API key saved")).toBeVisible();
  await expectNoViolations(page, "model connection");
  await page.getByRole("button", { name: "Connect your own model for Reviewer" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByRole("radio", { name: "OpenAI-compatible" }).click();
  await dialog.getByLabel("Base URL").fill("https://models.example.org/v1");
  await dialog.getByLabel("Model ID").fill("small-notools-model");
  await dialog.getByLabel("API key").fill("sk-test-placeholder-value");
  await dialog.getByRole("button", { name: "Save connection" }).click();
  await expect(dialog.getByText("Test the connection first.")).toBeVisible();
  await dialog.getByRole("button", { name: "Test connection" }).click();
  await expect(dialog.getByText("The connection test didn't pass.")).toBeVisible();
  await expectNoViolations(page, "failed connection test");
  await dialog.getByLabel("Model ID").fill("in-house-reviewer-3");
  await dialog.getByRole("button", { name: "Test connection" }).click();
  await expect(dialog.getByText("The model answered a tool call and returned valid JSON.")).toBeVisible();
  await dialog.getByRole("button", { name: "Save connection" }).click();
  await expect(page.getByRole("region", { name: "Reviewer" }).getByText("in-house-reviewer-3")).toBeVisible();
  await expect(page.getByText("sk-test-placeholder-value")).toHaveCount(0);
  await expect(page.getByText("API key saved")).toHaveCount(2);
});

test("Model connection: changing the provider asks for the API key again", async ({ page }) => {
  await page.goto("/admin/model-connection?as=org-admin");
  await page.getByRole("button", { name: "Edit the Second check connection" }).click();
  const dialog = page.getByRole("dialog");
  await expect(dialog.getByText("Leave empty to keep the saved key.")).toBeVisible();
  await dialog.getByRole("radio", { name: "Anthropic" }).click();
  await expect(dialog.getByText("Enter the API key again: the provider or base URL changed.")).toBeVisible();
  await dialog.getByRole("button", { name: "Test connection" }).click();
  await expect(dialog.getByRole("alert")).toContainText("Enter the API key again");
  await expect(dialog.getByLabel("API key")).toBeFocused();
  await expectNoViolations(page, "key required again");
  await dialog.getByLabel("API key").fill("sk-another-placeholder");
  await dialog.getByRole("button", { name: "Test connection" }).click();
  await expect(dialog.getByText("The model answered a tool call and returned valid JSON.")).toBeVisible();
  await dialog.getByRole("button", { name: "Save connection" }).click();
  const card = page.getByRole("region", { name: "Second check" });
  await expect(card.getByText("Anthropic")).toBeVisible();
  await expect(card.getByText("Base URL")).toHaveCount(0);
});

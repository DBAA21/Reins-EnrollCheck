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
  for (const path of ["/admin", "/admin/users", "/admin/checklists", "/admin/knowledge"]) {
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
  await expect(page.getByRole("link", { name: "Maple Grove Services" })).toHaveCount(0);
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

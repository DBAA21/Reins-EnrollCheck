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

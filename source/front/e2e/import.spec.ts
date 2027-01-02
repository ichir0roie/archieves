import { expect, test } from "@playwright/test";
import { ensureRegistered } from "./ensureRegistered";

// Needs archieves-api running (see .claude/docs/testing.md's "E2E"): the upload is
// rejected by the API, not by the page.

test.beforeEach(async ({ page }) => {
  await ensureRegistered(page);
  await page.goto("/settings");
  await expect(page.locator("header")).toContainText("設定");
});

test("the import button stays disabled until a file is chosen", async ({ page }) => {
  await expect(page.getByRole("button", { name: "インポート", exact: true })).toBeDisabled();
  await expect(page.getByRole("button", { name: "ファイルを選択" })).toBeEnabled();
});

test("choosing a file names it on the picker button", async ({ page }) => {
  await page.locator('input[type="file"]').setInputFiles({
    name: "backup.sqlite",
    mimeType: "application/octet-stream",
    buffer: Buffer.from("not a database"),
  });

  await expect(page.getByRole("button", { name: "backup.sqlite" })).toBeVisible();
  await expect(page.getByRole("button", { name: "インポート", exact: true })).toBeEnabled();
});

test("a file that is not a SQLite backup is reported as an error", async ({ page }) => {
  await page.locator('input[type="file"]').setInputFiles({
    name: "backup.sqlite",
    mimeType: "application/octet-stream",
    buffer: Buffer.from("definitely not a database"),
  });
  await page.getByRole("button", { name: "インポート", exact: true }).click();

  const alert = page.locator(".api-error");
  await expect(alert).toBeVisible();
  await expect(alert).toContainText("Not a valid SQLite file");
  await expect(page.getByText("インポートが完了しました")).toHaveCount(0);
});

test("exported records come back with the diary and sight marks", async ({ page }) => {
  const exported = await page.request.get("/api/v1/export/records.db");
  expect(exported.ok()).toBeTruthy();
  await page.getByLabel("エクスポート元").selectOption("archieves");
  await page.locator('input[type="file"]').setInputFiles({
    name: "records.db",
    mimeType: "application/vnd.sqlite3",
    buffer: await exported.body(),
  });
  await page.getByRole("button", { name: "インポート", exact: true }).click();

  // 本人に取り込み直したので、日記と目盛りは重ねない
  await expect(page.locator(".import-result")).toContainText("日記 0 件 / 目盛り 0 件");
});

import { randomInt } from "node:crypto";
import { expect, test, type Page } from "@playwright/test";
import { ensureRegistered } from "./ensureRegistered";

// 照準の目盛り帳: 弓と距離ごとの値を、ゲーム設定の一行と、一覧の画面から書く

test.beforeEach(async ({ page }) => {
  await ensureRegistered(page);
});

/** ほかのテストや前の回と重なりにくい距離(選択肢に無い 71〜89m)。前の回の行が残っていれば先に消す */
async function freshDistance(page: Page, bowType: string): Promise<number> {
  const distanceM = randomInt(71, 90);
  const marks = (await (await page.request.get("/api/v1/sight-marks")).json()) as Array<{
    id: number;
    bow_type: string;
    distance_m: number;
  }>;
  for (const mark of marks) {
    if (mark.bow_type === bowType && mark.distance_m === distanceM) {
      await page.request.delete(`/api/v1/sight-marks/${mark.id}`);
    }
  }
  return distanceM;
}

test("a sight mark written in the game setup shows up for that distance", async ({ page }) => {
  const distanceM = await freshDistance(page, "recurve");
  await page.goto("/game/setup");
  await page.getByRole("group", { name: "距離 (m)" }).getByRole("button", { name: "その他" }).click();
  await page.getByRole("dialog").getByLabel("距離 (m)").fill(String(distanceM));
  await page.getByRole("dialog").getByRole("button", { name: "決定" }).click();
  const line = page.locator(".SightMarkLine");
  await expect(line.locator(".SightMarkLatest")).toHaveCount(0);

  await line.getByRole("button", { name: "照準を書く" }).click();
  const dialog = page.getByRole("dialog", { name: "照準を書く" });
  await expect(dialog).toContainText(`リカーブ ${distanceM}m`);
  await expect(dialog.getByRole("button", { name: "保存" })).toBeDisabled();
  await dialog.getByLabel("照準").fill("4.2");
  await dialog.getByRole("button", { name: "保存" }).click();

  await expect(line.locator(".SightMarkLatest")).toContainText("4.2");
  // 弓を変えれば、その弓の値(無い)に変わる
  await page.getByRole("group", { name: "弓の種類" }).getByRole("button", { name: "コンパウンド" }).click();
  await expect(line.locator(".SightMarkLatest").filter({ hasText: "4.2" })).toHaveCount(0);
});

test("the list keeps earlier marks and lets them be corrected and deleted", async ({ page }) => {
  const distanceM = await freshDistance(page, "barebow");
  await page.goto("/sight-marks");
  await page.getByRole("button", { name: "距離を足す" }).click();
  const add = page.getByRole("dialog", { name: "照準を書く" });
  await add.getByRole("button", { name: "ベアボウ" }).click();
  await add.getByLabel("距離 (m)").fill(String(distanceM));
  await add.getByLabel("照準").fill("タブの3目盛り下");
  await add.getByLabel("合わせた日").fill("2026-01-10");
  await add.getByRole("button", { name: "保存" }).click();

  const card = page
    .locator(".SightMarkBow")
    .filter({ hasText: "ベアボウ" })
    .locator(`.SightMarkCard[data-distance="${distanceM}"]`);
  await expect(card.locator(".SightMarkValue")).toHaveText("タブの3目盛り下");

  // 新しい日の値が今の値になり、前の値は残る
  await card.getByRole("button", { name: "新しい値" }).click();
  await page.getByRole("dialog").getByLabel("照準").fill("タブの4目盛り下");
  await page.getByRole("dialog").getByLabel("メモ(任意)").fill("矢を替えた");
  await page.getByRole("dialog").getByRole("button", { name: "保存" }).click();
  await expect(card.locator(".SightMarkValue")).toHaveText("タブの4目盛り下");
  await expect(card.locator(".SightMarkRow")).toHaveCount(2);
  await expect(card).toContainText("矢を替えた");

  // 新しい方を消すと、前の値に戻る
  await card.locator(".SightMarkRow").first().click();
  await page.getByRole("dialog").getByRole("button", { name: "削除" }).click();
  await page.locator(".SightMarkDeleteConfirm").click();
  await expect(card.locator(".SightMarkRow")).toHaveCount(1);
  await expect(card.locator(".SightMarkValue")).toHaveText("タブの3目盛り下");
  await expect(card).toContainText("2026/1/10");
});

test("the last sight mark stays on the game setup even when it fails to reload", async ({ page }) => {
  // 目盛り帳を一度開くと、ゲーム設定に出す控えが端末に残る
  const saved = await page.request.put("/api/v1/sight-marks", {
    data: { bow_type: "recurve", distance_m: 70, value: "控えの値", recorded_on: "2026-12-24" },
  });
  expect(saved.ok()).toBeTruthy();
  await page.goto("/sight-marks");
  await expect(page.locator(".SightMarkCard").first()).toBeVisible();

  await page.route("**/api/v1/sight-marks", (route) =>
    route.fulfill({ status: 500, json: { detail: "broken" } }),
  );
  await page.goto("/game/setup");

  await expect(page.locator(".SightMarkLatest")).toContainText("控えの値");
  await expect(page.getByRole("button", { name: "ゲーム開始" })).toBeEnabled();
  await expect(page).toHaveURL(/\/game\/setup$/);
});

test("the settings screen leads to the sight marks", async ({ page }) => {
  await page.goto("/settings");
  await page.getByRole("link", { name: "照準の目盛り帳" }).click();
  await expect(page).toHaveURL(/\/sight-marks$/);
  await expect(page.getByRole("heading", { name: "照準の目盛り帳" })).toBeVisible();
});

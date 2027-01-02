import { randomUUID } from "node:crypto";
import { expect, test, type Page } from "@playwright/test";
import { ensureRegistered } from "./ensureRegistered";
import { finishSheet, shoot, startGame } from "./scoreEntry";

// 場所の記録: ゲーム設定の閉じた欄に書き、スコアの画面と統計の絞り込みに出る。書かなくてもよい

test.beforeEach(async ({ page }) => {
  await ensureRegistered(page);
});

const conditions = (page: Page) => page.locator(".GameConditions");

async function openConditions(page: Page) {
  await conditions(page).locator("summary").click();
  await expect(conditions(page).getByLabel("場所")).toBeVisible();
}

test("the place is optional and stays closed until it is needed", async ({ page }) => {
  await page.goto("/game/setup");

  await expect(conditions(page)).toBeVisible();
  await expect(conditions(page).getByLabel("場所")).toBeHidden();
  await expect(conditions(page).locator(".GameConditionsValue")).toHaveText("未設定");

  await startGame(page, { endSize: 1, roundSize: 1, gameSize: 1 });
  await shoot(page, "9", 1);
  await finishSheet(page);

  await expect(page.locator(".GameSummary")).toBeVisible();
  await expect(page.locator(".GameConditionList")).toHaveCount(0);
});

test("a place is recorded, suggested next time and usable as a statistics filter", async ({ page }) => {
  // ほかのテストの記録と重ならない名前
  const place = `射場 ${randomUUID().slice(0, 8)}`;
  await page.goto("/game/setup");
  await openConditions(page);
  await conditions(page).getByLabel("場所").fill(`  ${place} `);
  await expect(conditions(page).locator(".GameConditionsValue")).toHaveText(place);
  await page.getByLabel("1エンドの矢数").fill("1");
  await page.getByLabel("エンド数").fill("1");
  await page.getByLabel("ラウンド数").fill("1");
  await page.getByRole("button", { name: "ゲーム開始" }).click();
  await shoot(page, "8", 1);
  await finishSheet(page);
  await expect(page.locator(".GameConditionList")).toContainText(place);

  // 次のゲームは同じ場所で始まる。消しても、候補から選び直せる
  await page.goto("/game/setup");
  await expect(conditions(page).locator(".GameConditionsValue")).toHaveText(place);
  await openConditions(page);
  await conditions(page).getByLabel("場所").fill("");
  await conditions(page).getByLabel("場所").fill(place.slice(0, 6));
  await page.getByRole("option", { name: place }).click();
  await expect(conditions(page).locator(".GameConditionsValue")).toHaveText(place);

  // 統計を場所で絞ると、この一矢だけになる
  await page.goto("/analysis");
  await page.locator(".AnalysisConditions summary").click();
  await page.getByLabel("場所").click();
  await page.getByRole("dialog", { name: "場所" }).getByRole("button", { name: place }).click();
  const perArrow = page.locator(".stat-card").filter({ hasText: "矢1本あたり" });
  await expect(perArrow.locator(".average .value")).toHaveText("8");
});

test("the place can be corrected from the game settings while scoring", async ({ page }) => {
  await startGame(page, { endSize: 1, roundSize: 1, gameSize: 1 });
  await shoot(page, "7", 1);
  await page.getByRole("button", { name: "ゲーム設定" }).click();
  await openConditions(page);
  await conditions(page).getByLabel("場所").fill("直した射場");
  await page.getByRole("dialog").getByRole("button", { name: "決定" }).click();

  await finishSheet(page);
  await expect(page.locator(".GameConditionList")).toContainText("直した射場");
});

test("a game can start even when the place suggestions fail to load", async ({ page }) => {
  await page.route("**/api/v1/games/places", (route) =>
    route.fulfill({ status: 500, json: { detail: "broken" } }),
  );
  await page.goto("/game/setup");
  await openConditions(page);

  await expect(page).toHaveURL(/\/game\/setup$/);
  await expect(page.getByRole("button", { name: "ゲーム開始" })).toBeEnabled();
});

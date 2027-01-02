import { randomUUID } from "node:crypto";
import { expect, test, type Page } from "@playwright/test";
import { ensureRegistered } from "./ensureRegistered";
import { finishSheet, shoot } from "./scoreEntry";

// 屋内外・天気・風: 場所と同じ閉じた欄からボタンで選ぶ。どれも選ばなくてよい

test.beforeEach(async ({ page }) => {
  await ensureRegistered(page);
});

const conditions = (page: Page) => page.locator(".GameConditions");
const summary = (page: Page) => conditions(page).locator(".GameConditionsValue");

async function choose(page: Page, group: string, option: string) {
  await conditions(page)
    .getByRole("group", { name: group })
    .getByRole("button", { name: option, exact: true })
    .click();
}

async function openSetup(page: Page) {
  await page.goto("/game/setup");
  await conditions(page).locator("summary").click();
  await expect(conditions(page).getByRole("group", { name: "屋内外" })).toBeVisible();
}

test("a chosen condition is cleared by tapping it again, and meaningless ones disappear", async ({ page }) => {
  await openSetup(page);

  await choose(page, "天気", "晴れ");
  await expect(summary(page)).toHaveText("晴れ");
  await choose(page, "天気", "晴れ");
  await expect(summary(page)).toHaveText("未設定");

  // 無風なら風の向きは無い
  await choose(page, "風の向き", "左から");
  await choose(page, "風の強さ", "無風");
  await expect(summary(page)).toHaveText("無風");
  await expect(conditions(page).getByRole("group", { name: "風の向き" })).toHaveCount(0);

  // 屋内なら天気も風も無い
  await choose(page, "天気", "雨");
  await choose(page, "屋内外", "屋内");
  await expect(summary(page)).toHaveText("屋内");
  await expect(conditions(page).getByRole("group", { name: "天気" })).toHaveCount(0);
  await expect(conditions(page).getByRole("group", { name: "風の強さ" })).toHaveCount(0);
});

test("weather and wind are recorded, filter the statistics and are not carried over", async ({ page }) => {
  const place = `射場 ${randomUUID().slice(0, 8)}`;
  await openSetup(page);
  await conditions(page).getByLabel("場所").fill(place);
  await choose(page, "屋内外", "屋外");
  await choose(page, "天気", "くもり");
  await choose(page, "風の強さ", "強い");
  await choose(page, "風の向き", "向かい風");
  await expect(summary(page)).toHaveText(`${place}・屋外・くもり・強い(向かい風)`);
  await page.getByLabel("1エンドの矢数").fill("1");
  await page.getByLabel("エンド数").fill("1");
  await page.getByLabel("ラウンド数").fill("1");
  await page.getByRole("button", { name: "ゲーム開始" }).click();
  await shoot(page, "6", 1);
  await finishSheet(page);
  const list = page.locator(".GameConditionList");
  await expect(list).toContainText("くもり");
  await expect(list).toContainText("強い(向かい風)");

  // 次のゲームに残るのは場所と屋内外だけ
  await page.goto("/game/setup");
  await expect(summary(page)).toHaveText(`${place}・屋外`);

  // 場所と天気で絞ると、この一矢だけになる
  await page.goto("/analysis");
  const filters = page.locator(".AnalysisConditions");
  await filters.locator("summary").click();
  for (const [label, option] of [
    ["場所", place],
    ["天気", "くもり"],
  ]) {
    await filters.getByLabel(label).click();
    await page.getByRole("dialog", { name: label }).getByRole("button", { name: option }).click();
  }
  await expect(filters.locator(".conditions-value")).toHaveText(`${place}・くもり`);
  const perArrow = page.locator(".stat-card").filter({ hasText: "矢1本あたり" });
  await expect(perArrow.locator(".average .value")).toHaveText("6");
});

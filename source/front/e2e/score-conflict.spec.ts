import { expect, test, type Page } from "@playwright/test";
import { ensureRegistered } from "./ensureRegistered";
import { recordGame } from "./recordGame";
import { finishSheet, recordedArrows, reloadPage, shoot } from "./scoreEntry";

// 保存したゲームの入力を開いたまま、同じゲームをほかの画面・端末で変える・消す。ほかの端末の代わりに、
// 画面と同じログインで API を直に叩く

const ROUTE_TIMEOUT = 15_000;
const LATER_COMMENT = "あとから書いた";

test.beforeEach(async ({ page }) => {
  await ensureRegistered(page);
});

async function openForEditing(page: Page) {
  await page.getByRole("button", { name: "編集(入力画面に戻る)" }).click();
  await expect(page).toHaveURL(/\/game\/score-card$/, { timeout: ROUTE_TIMEOUT });
  await expect(recordedArrows(page).first()).toBeVisible({ timeout: ROUTE_TIMEOUT });
}

/** 一本だけ点数を変え、保存していない変更を作る */
async function changeOneArrow(page: Page) {
  await page.getByRole("button", { name: "1矢戻る", exact: true }).click();
  await shoot(page, "5", 1);
}

async function commentElsewhere(page: Page, gameId: string) {
  const response = await page.request.put(`/api/v1/games/${gameId}/comment`, {
    data: { body: LATER_COMMENT },
  });
  expect(response.ok()).toBeTruthy();
}

async function readSheet(page: Page, gameId: string | number) {
  return (await page.request.get(`/api/v1/games/${gameId}/sheet`)).json();
}

/** 保存しようとして、どうするかを尋ねられるまで進む */
async function finishIntoConflict(page: Page, title: string) {
  await page.getByRole("button", { name: "終了" }).click();
  const dialog = page.getByRole("dialog", { name: title });
  await expect(dialog).toBeVisible({ timeout: ROUTE_TIMEOUT });
  return dialog;
}

const CHANGED = "このゲームは、ほかの所で変わっています";
const GONE = "このゲームは削除されています";

test("an untouched game in progress is refreshed before it is finished", async ({ page }) => {
  const game = await recordGame(page);
  await openForEditing(page);
  await page.getByRole("button", { name: "ホームへ戻る" }).click();
  await commentElsewhere(page, game.id);

  await page.goto("/game/score-card");
  await expect(page.locator(".CommentBar")).toBeVisible({ timeout: ROUTE_TIMEOUT });
  await finishSheet(page);

  await expect(page.locator(".GameComment")).toContainText(LATER_COMMENT, { timeout: ROUTE_TIMEOUT });
});

test("a changed game asks before overwriting, and overwriting keeps what is on the screen", async ({
  page,
}) => {
  const game = await recordGame(page);
  await openForEditing(page);
  await changeOneArrow(page);
  await commentElsewhere(page, game.id);

  const dialog = await finishIntoConflict(page, CHANGED);
  // まだ何も上書きしていない。閉じても入力は残る
  expect((await readSheet(page, game.id)).comment).toBe(LATER_COMMENT);
  await dialog.getByRole("button", { name: "閉じる" }).click();
  await expect(recordedArrows(page)).toHaveCount(6);

  await (await finishIntoConflict(page, CHANGED))
    .getByRole("button", { name: "この画面の内容で上書きする" })
    .click();
  await expect(page).toHaveURL(new RegExp(`/score-view/?\\?gameId=${game.id}$`), {
    timeout: ROUTE_TIMEOUT,
  });
  const saved = await readSheet(page, game.id);
  expect(saved.comment).toBeNull();
  expect(saved.rounds[0].ends[0].points.at(-1).score).toBe(5);
});

test("a changed game can be saved as another game", async ({ page }) => {
  const game = await recordGame(page);
  await openForEditing(page);
  await changeOneArrow(page);
  await commentElsewhere(page, game.id);

  await (await finishIntoConflict(page, CHANGED))
    .getByRole("button", { name: "別のゲームとして保存する" })
    .click();
  await expect(page).toHaveURL(/\/score-view\/?\?gameId=\d+$/, { timeout: ROUTE_TIMEOUT });
  const newId = new URL(page.url()).searchParams.get("gameId");

  expect(newId).not.toBe(game.id);
  const original = await readSheet(page, game.id);
  expect(original.comment).toBe(LATER_COMMENT);
  expect(original.rounds[0].ends[0].points.at(-1).score).toBe(10);
  const copied = await readSheet(page, newId as string);
  expect(copied.rounds[0].ends[0].points.at(-1).score).toBe(5);
});

test("a changed game can be reloaded to continue from the latest record", async ({ page }) => {
  const game = await recordGame(page);
  await openForEditing(page);
  await changeOneArrow(page);
  await commentElsewhere(page, game.id);

  await (await finishIntoConflict(page, CHANGED))
    .getByRole("button", { name: "この画面の変更を捨てて読み直す" })
    .click();
  await expect(page.getByRole("dialog")).toHaveCount(0);
  await expect(recordedArrows(page)).toHaveText(["10", "10", "10", "10", "10", "10"]);

  await finishSheet(page);
  expect((await readSheet(page, game.id)).comment).toBe(LATER_COMMENT);
});

test("the entry of a deleted game can be saved as another game or discarded", async ({ page }) => {
  const game = await recordGame(page);
  await openForEditing(page);
  await changeOneArrow(page);
  expect((await page.request.delete(`/api/v1/games/${game.id}`)).ok()).toBeTruthy();

  // 保存していない変更があるので、読み込み直しても入力は残る
  await reloadPage(page);
  await expect(recordedArrows(page)).toHaveCount(6, { timeout: ROUTE_TIMEOUT });
  await (await finishIntoConflict(page, GONE))
    .getByRole("button", { name: "別のゲームとして保存する" })
    .click();
  await expect(page).toHaveURL(/\/score-view\/?\?gameId=\d+$/, { timeout: ROUTE_TIMEOUT });
  const newId = new URL(page.url()).searchParams.get("gameId") as string;
  expect(newId).not.toBe(game.id);

  await expect(page.locator("table")).toBeVisible({ timeout: ROUTE_TIMEOUT });
  await openForEditing(page);
  await changeOneArrow(page);
  expect((await page.request.delete(`/api/v1/games/${newId}`)).ok()).toBeTruthy();
  await (await finishIntoConflict(page, GONE))
    .getByRole("button", { name: "この入力を捨てる" })
    .click();
  await expect(page).toHaveURL(/\/$/, { timeout: ROUTE_TIMEOUT });
  await page.goto("/game/score-card");
  // 入力の途中のゲームが無いので、ホームへ戻る
  await expect(page).toHaveURL(/\/$/, { timeout: ROUTE_TIMEOUT });
});

test("deleting a game on the score view also drops its entry in progress", async ({ page }) => {
  const game = await recordGame(page);
  await openForEditing(page);
  await page.goto(`/score-view?gameId=${game.id}`);
  await page.getByRole("button", { name: "設定", exact: true }).click();
  await page.locator(".DeleteGameButton").click();
  await page.locator(".DeleteConfirm").click();
  await expect(page).toHaveURL(/\/score-log$/, { timeout: ROUTE_TIMEOUT });

  await page.goto("/game/score-card");
  await expect(page).toHaveURL(/\/$/, { timeout: ROUTE_TIMEOUT });
});

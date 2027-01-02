import { expect, test } from "@playwright/test";
import { ensureRegistered } from "./ensureRegistered";
import { recordGame } from "./recordGame";

// API が要る(.claude/docs/testing.md の「E2E」)。トークンの発行には数の上限があり、db は E2E をまたいで
// 残るので、この spec のトークンは終わりに消す(落ちて残ったものは次の回の初めに消す)
const TOKEN_NAME = "E2E AIコメント";

test("Claude Code がトークンで書いた AIコメントをスコアの最後に出し、右上の設定から消すと枠ごと消える", async ({ page, request }) => {
  await ensureRegistered(page);
  for (const token of await (await page.request.get("/api/v1/access-tokens")).json()) {
    if (token.name === TOKEN_NAME) await page.request.delete(`/api/v1/access-tokens/${token.id}`);
  }
  const game = await recordGame(page);
  const issued = await (await page.request.post("/api/v1/access-tokens", { data: { name: TOKEN_NAME } })).json();
  const auth = { Authorization: `Bearer ${issued.token}` };

  try {
    const panel = page.locator(".AiComment");
    // 書く前は、AIコメントの枠を出さない(機能があることも見せない)
    await page.goto(`/score-view?gameId=${game.id}`);
    await expect(page.locator(".GameSummary")).toBeVisible();
    await expect(panel).toHaveCount(0);

    // Claude Code がする読み書き(ブラウザのログインを持たない request で、トークンだけを付ける)
    const sheets = await request.get("/api/v1/games/sheets?limit=30", { headers: auth });
    expect(sheets.status()).toBe(200);
    expect((await sheets.json()).map((s: { id: number }) => s.id)).toContain(Number(game.id));
    const body = `E2E の AIコメント ${Date.now()}\n- 後半のエンドで右上に散っています`;
    const written = await request.put(`/api/v1/games/${game.id}/ai-comment`, {
      headers: auth,
      data: { body },
    });
    expect(written.status()).toBe(200);

    await page.goto(`/score-view?gameId=${game.id}`);
    await expect(panel.locator(".AiCommentText")).toHaveText(body);
    await expect(panel).toContainText(TOKEN_NAME);

    // 削除は右上の設定から選び、確かめてから消す
    await page.getByRole("button", { name: "設定", exact: true }).click();
    await page.getByRole("dialog", { name: "設定" }).getByRole("button", { name: "AIコメントを削除" }).click();
    await page.getByRole("dialog", { name: "AIコメントを削除" }).getByRole("button", { name: "削除", exact: true }).click();
    // 無いときは枠ごと出さない
    await expect(panel).toHaveCount(0);
  } finally {
    await page.request.delete(`/api/v1/access-tokens/${issued.id}`);
  }
});

// 画面から頼む AI コメントは、本人の同意と、Claude を呼ぶ Lambda が要る。E2E では API の応答を差し替え、画面だけを確かめる
test("画面から頼んだ AIコメントは、書いている間・書けなかったとき・頼み直しを画面に出す", async ({ page }) => {
  await ensureRegistered(page);
  const game = await recordGame(page);
  const funding = { funding: "free", free_remaining: 3, raises_to_usd: null, limit_reached: false };
  let state = { ...funding, status: "failed" as string | null, can_request: true };
  let written = false;
  await page.route(`**/api/v1/games/${game.id}/ai-comment/state`, (route) => route.fulfill({ json: state }));
  await page.route(`**/api/v1/games/${game.id}/ai-comment/request`, (route) => {
    state = { ...funding, status: "pending", can_request: false };
    return route.fulfill({ json: state });
  });
  await page.route(`**/api/v1/games/${game.id}/sheet`, async (route) => {
    const response = await route.fetch();
    const sheet = await response.json();
    const at = "2026-01-01T00:00:00Z";
    if (written) sheet.ai_comment = { body: "頼んだ本文", author: "Claude", created_at: at, updated_at: at };
    await route.fulfill({ response, json: sheet });
  });

  await page.goto(`/score-view?gameId=${game.id}`);
  const panel = page.locator(".AiComment");
  await expect(panel).toContainText("AI がコメントを書けませんでした");

  await expect(panel.locator(".AiFundingNote")).toContainText("あと 3 回");
  await panel.getByRole("button", { name: "AI にコメントを書いてもらう" }).click();
  await expect(panel.getByRole("status")).toContainText("AI がコメントを書いています");
  await expect(panel.getByRole("button")).toHaveCount(0);

  // 書き終わったら、開き直さなくても本文に替わる
  written = true;
  state = { ...funding, free_remaining: 2, status: "done", can_request: true };
  await expect(panel.locator(".AiCommentText")).toHaveText("頼んだ本文", { timeout: 15_000 });
  await expect(panel.getByRole("status")).toHaveCount(0);
  await expect(panel.getByRole("button", { name: "書き直してもらう" })).toBeVisible();
  await expect(panel.locator(".AiFundingNote")).toContainText("あと 2 回");
});

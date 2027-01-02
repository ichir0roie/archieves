import { expect, test } from "@playwright/test";
import { ensureRegistered } from "./ensureRegistered";

// 件数の多い一覧は、続きがあれば「続きを読む」を出す。件数を揃えるため、API の応答を差し替える

const PAGE_SIZE = 50;

test.beforeEach(async ({ page }) => {
  await ensureRegistered(page);
});

test("the trash shows the rest of the deleted games on demand", async ({ page }) => {
  const games = Array.from({ length: PAGE_SIZE + 3 }, (_, index) => ({
    id: 900_000 - index,
    recorded_at: "2026-10-11",
    deleted_at: "2026-10-12T00:00:00Z",
  }));
  await page.route("**/api/v1/trash/games?*", (route) => {
    const query = new URL(route.request().url()).searchParams;
    const skip = Number(query.get("skip"));
    return route.fulfill({ json: games.slice(skip, skip + Number(query.get("limit"))) });
  });
  await page.route("**/api/v1/games/*/restore", (route) => {
    const id = Number(route.request().url().split("/").at(-2));
    const index = games.findIndex((game) => game.id === id);
    const [restored] = games.splice(index, 1);
    return route.fulfill({ json: restored });
  });

  await page.goto("/score-log/trash");
  const rows = page.locator(".TrashList .ScoreLogGame");
  await expect(rows).toHaveCount(PAGE_SIZE);

  // 戻したゲームの分だけ API の並びが詰まっても、続きを読み飛ばさない
  await rows.first().locator(".RestoreGameButton").click();
  await expect(rows).toHaveCount(PAGE_SIZE - 1);
  await page.locator(".LoadMoreButton").click();
  await expect(rows).toHaveCount(PAGE_SIZE + 2);
  await expect(page.locator(".LoadMoreButton")).toHaveCount(0);
});

test("the ranking filters by an organization chosen from the suggestions", async ({ page }) => {
  await page.route("**/api/v1/organizations/search?*", (route) =>
    route.fulfill({ json: [{ id: 12345, name: "東京アーチェリークラブ" }] }),
  );
  await page.goto("/ranking");
  const input = page.getByRole("combobox", { name: "所属" });
  await input.fill("東京");

  const filtered = page.waitForRequest((request) => request.url().includes("organization_id=12345"));
  await page.getByRole("option", { name: "東京アーチェリークラブ" }).click();
  await filtered;

  // 打ち直したら絞り込みを外す
  const cleared = page.waitForRequest(
    (request) => request.url().includes("/public/ranking") && !request.url().includes("organization_id"),
  );
  await input.fill("");
  await cleared;
});

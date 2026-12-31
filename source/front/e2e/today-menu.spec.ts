import { expect, test, type Page } from "@playwright/test";
import { ensureRegistered } from "./ensureRegistered";

// API が要る(.claude/docs/testing.md の「E2E」)。利用者は E2E で共通で、書いたメニューはその日のあいだ残るので、
// まだ無いとき・画面から頼むときは API の応答を差し替え、画面だけを確かめる
const TOKEN_NAME = "E2E 今日のメニュー";

type State = {
  menu_date: string;
  menu: { menu_date: string; body: string; author: string; updated_at: string } | null;
  status: string | null;
  can_request: boolean;
  needs_consent: boolean;
};

const NO_MENU: State = {
  menu_date: "2026-01-05",
  menu: null,
  status: null,
  can_request: false,
  needs_consent: false,
};

/** 応答を差し替える。返した state を書き換えると、次に読んだときから変わる */
async function mockTodayMenu(page: Page, initial: Partial<State>) {
  const mock = { state: { ...NO_MENU, ...initial }, requests: 0 };
  await page.route("**/api/v1/today-menu", (route) => route.fulfill({ json: mock.state }));
  await page.route("**/api/v1/today-menu/request", (route) => {
    mock.requests += 1;
    mock.state = { ...mock.state, status: "pending", can_request: false };
    return route.fulfill({ json: mock.state });
  });
  return mock;
}

test("本人の AI がトークン(MCP)で書いたメニューを、ホームのボタンから見られる", async ({ page, request }) => {
  await ensureRegistered(page);
  for (const token of await (await page.request.get("/api/v1/access-tokens")).json()) {
    if (token.name === TOKEN_NAME) await page.request.delete(`/api/v1/access-tokens/${token.id}`);
  }
  const issued = await (await page.request.post("/api/v1/access-tokens", { data: { name: TOKEN_NAME } })).json();

  try {
    const body = `【今日の目標】\n・E2E ${Date.now()}`;
    const written = await request.post("/api/v1/mcp", {
      headers: { Authorization: `Bearer ${issued.token}` },
      data: {
        jsonrpc: "2.0",
        id: 1,
        method: "tools/call",
        params: { name: "write_today_menu", arguments: { body } },
      },
    });
    expect((await written.json()).result.isError).toBe(false);

    await page.goto("/");
    await page.getByRole("link", { name: /今日のメニュー/ }).click();
    await expect(page).toHaveURL(/\/today-menu$/);
    const panel = page.locator(".TodayMenu");
    await expect(panel.locator(".TodayMenuText")).toHaveText(body);
    await expect(panel).toContainText(TOKEN_NAME);
    // 本人の AI が書いたものは、画面から書き直させない
    await expect(panel.getByRole("button")).toHaveCount(0);
  } finally {
    await page.request.delete(`/api/v1/access-tokens/${issued.id}`);
  }
});

test("AI の利用を開けていない人には、頼むボタンを出さず、自分の AI への頼み方を出す", async ({ page }) => {
  await ensureRegistered(page);
  const mock = await mockTodayMenu(page, {});

  await page.goto("/today-menu");

  const panel = page.locator(".TodayMenu");
  await expect(panel.locator(".TodayMenuHowTo")).toContainText("今日のメニューを書いて");
  await expect(panel.getByRole("button")).toHaveCount(0);
  expect(mock.requests).toBe(0);
});

test("AI の利用を開けてあっても、同意がまだなら書かせず、設定へ案内する", async ({ page }) => {
  await ensureRegistered(page);
  const mock = await mockTodayMenu(page, { needs_consent: true });
  await page.route("**/api/v1/users/me/ai", (route) =>
    route.fulfill({
      json: {
        available: true,
        consented: route.request().method() === "PUT",
      },
    }),
  );

  await page.goto("/today-menu");
  await expect(page.locator(".TodayMenuHowTo")).toHaveCount(0);
  expect(mock.requests).toBe(0);

  await page.locator(".TodayMenuConsent").getByRole("link").click();
  const consent = page.locator(".AiConsent");
  await expect(consent).toContainText("Anthropic");
  await consent.getByRole("button", { name: "同意して使う" }).click();
  await expect(consent.getByRole("button", { name: "同意を取り消す" })).toBeVisible();
});

test("AI の利用を開けてある人が開くと、そのまま書かせ、書けたら開き直さなくても出る", async ({ page }) => {
  await ensureRegistered(page);
  const mock = await mockTodayMenu(page, { can_request: true });

  await page.goto("/today-menu");
  const panel = page.locator(".TodayMenu");
  await expect(panel.getByRole("status")).toContainText("AI が今日のメニューを書いています");
  await expect(panel.locator(".TodayMenuHowTo")).toHaveCount(0);

  mock.state = {
    ...mock.state,
    menu: {
      menu_date: NO_MENU.menu_date,
      body: "自動の本文",
      author: "Claude",
      updated_at: "2026-01-05T00:00:00Z",
    },
    status: "done",
    can_request: true,
  };
  await expect(panel.locator(".TodayMenuText")).toHaveText("自動の本文");
  await expect(panel.getByRole("status")).toHaveCount(0);

  await panel.getByRole("button", { name: "書き直してもらう" }).click();
  await expect(panel.getByRole("status")).toContainText("AI が書き直しています");
  await expect(panel.locator(".TodayMenuText")).toHaveText("自動の本文");
});

test("書けなかったときは、開いただけでは頼み直さず、ボタンで頼み直せる", async ({ page }) => {
  await ensureRegistered(page);
  const mock = await mockTodayMenu(page, { status: "failed", can_request: true });

  await page.goto("/today-menu");
  const panel = page.locator(".TodayMenu");
  await expect(panel).toContainText("AI が今日のメニューを書けませんでした");
  expect(mock.requests).toBe(0);

  await panel.getByRole("button", { name: "AI に書いてもらう" }).click();
  await expect(panel.getByRole("status")).toContainText("AI が今日のメニューを書いています");
  expect(mock.requests).toBe(1);
});

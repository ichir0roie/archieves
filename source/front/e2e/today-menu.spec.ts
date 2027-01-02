import { expect, test, type Page } from "@playwright/test";
import { ensureRegistered } from "./ensureRegistered";

// API が要る(.claude/docs/testing.md の「E2E」)。利用者は E2E で共通で、書いたメニューはその日のあいだ残るので、
// まだ無いとき・画面から頼むときは API の応答を差し替え、画面だけを確かめる
const TOKEN_NAME = "E2E 今日のメニュー";

type Menu = { menu_date: string; body: string; author: string; updated_at: string };

type State = {
  menu_date: string;
  menu: Menu | null;
  status: string | null;
  can_request: boolean;
  needs_consent: boolean;
  funding: string | null;
  free_remaining: number;
  raises_to_usd: number | null;
  limit_reached: boolean;
};

const NO_MENU: State = {
  menu_date: "2026-01-05",
  menu: null,
  status: null,
  can_request: false,
  needs_consent: false,
  funding: "free",
  free_remaining: 10,
  raises_to_usd: null,
  limit_reached: false,
};

const NO_BILLING = {
  accepts_subscription: false,
  price: {
    free_uses: 10,
    tiers: [{ max_uses: null, monthly_usd: 1 }],
    max_comments_per_day: 10,
  },
  plan: null,
  invoices: [],
};

/** 応答を差し替える。返した state を書き換えると、次に読んだときから変わる */
async function mockTodayMenu(page: Page, initial: Partial<State>, past: Menu[] = []) {
  const mock = { state: { ...NO_MENU, ...initial }, requests: 0 };
  await page.route("**/api/v1/today-menus?*", (route) => {
    const query = new URL(route.request().url()).searchParams;
    const before = query.get("before") ?? "";
    const menus = past.filter((menu) => menu.menu_date < before);
    return route.fulfill({ json: menus.slice(0, Number(query.get("limit"))) });
  });
  await page.route("**/api/v1/today-menu", (route) => route.fulfill({ json: mock.state }));
  await page.route("**/api/v1/today-menu/request", (route) => {
    mock.requests += 1;
    mock.state = { ...mock.state, status: "pending", can_request: false };
    return route.fulfill({ json: mock.state });
  });
  return mock;
}

test("本人の AI がトークン(MCP)で書いたメニューが、ホームを開くだけで出る", async ({ page, request }) => {
  await ensureRegistered(page);
  for (const token of await (await page.request.get("/api/v1/access-tokens")).json()) {
    if (token.name === TOKEN_NAME) await page.request.delete(`/api/v1/access-tokens/${token.id}`);
  }
  const issued = await (await page.request.post("/api/v1/access-tokens", { data: { name: TOKEN_NAME } })).json();

  try {
    const goal = `E2E ${Date.now()}`;
    const body = `【今日の目標】\n・${goal}`;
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
    const panel = page.locator(".TodayMenu");
    await expect(panel.getByRole("heading", { name: "今日の目標" })).toBeVisible();
    await expect(panel.locator(".TodayMenuText").getByRole("listitem")).toHaveText([goal]);
    await expect(panel).toContainText(TOKEN_NAME);
    // 一日一つなので、画面から書き直させない
    await expect(panel.getByRole("button")).toHaveCount(0);

    await page.getByRole("link", { name: "前の日までのメニューを見る" }).click();
    await expect(page).toHaveURL(/\/today-menu$/);
    await expect(panel.locator(".TodayMenuText").getByRole("listitem")).toHaveText([goal]);
  } finally {
    await page.request.delete(`/api/v1/access-tokens/${issued.id}`);
  }
});

/** 今日(日本時間)。ホームは、今日の分の控えだけを出す */
function todayInJapan() {
  return new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Tokyo" }).format(new Date());
}

test("ホームのボタンを押すとすぐに書かせ、ホームに出し、開き直しても残る", async ({ page }) => {
  await ensureRegistered(page);
  const today = todayInJapan();
  const mock = await mockTodayMenu(page, { menu_date: today, can_request: true });

  await page.goto("/");
  const start = page.locator(".TodayMenuStart");
  await expect(start).toBeEnabled();
  // 開いただけでは書かせない
  expect(mock.requests).toBe(0);

  await start.click();
  const panel = page.locator(".TodayMenu");
  await expect(panel.getByRole("status")).toContainText("AI が今日のメニューを書いています");
  await expect(page).toHaveURL(/\/$/);
  expect(mock.requests).toBe(1);

  // 書いている間に開き直しても、続きから出す
  await page.reload();
  await expect(panel.getByRole("status")).toBeVisible();
  mock.state = {
    ...mock.state,
    menu: { menu_date: today, body: "ホームの本文", author: "Claude", updated_at: `${today}T00:00:00Z` },
    status: "done",
  };
  await expect(panel.locator(".TodayMenuText")).toHaveText("ホームの本文");

  await page.reload();
  await expect(panel.locator(".TodayMenuText")).toHaveText("ホームの本文");
  await expect(start).toHaveCount(0);
  expect(mock.requests).toBe(1);
});

test("ホームを開いたあとに別の端末で書かれていたら、押しても書かせずに出す", async ({ page }) => {
  await ensureRegistered(page);
  const today = todayInJapan();
  const mock = await mockTodayMenu(page, { menu_date: today, can_request: true });
  await page.goto("/");
  const start = page.locator(".TodayMenuStart");
  await expect(start).toBeEnabled();

  mock.state = {
    ...mock.state,
    menu: { menu_date: today, body: "書いてある本文", author: "Claude", updated_at: `${today}T00:00:00Z` },
    status: "done",
    can_request: false,
  };
  await start.click();
  await expect(page.locator(".TodayMenuText")).toHaveText("書いてある本文");
  expect(mock.requests).toBe(0);
});

test("ホームで今日の分を読めなくても、エラーにせずボタンを出す", async ({ page }) => {
  await ensureRegistered(page);
  await page.route("**/api/v1/today-menu", (route) => route.fulfill({ status: 500, json: { detail: "x" } }));

  await page.goto("/");
  await expect(page.locator(".TodayMenuStart")).toBeEnabled();
  await expect(page.locator(".HomeMenu")).toBeVisible();
  await expect(page.getByRole("alert").filter({ hasText: /./ })).toHaveCount(0);
});

test("ホームで同意がまだなら、押したあとに設定への案内を出す", async ({ page }) => {
  await ensureRegistered(page);
  const mock = await mockTodayMenu(page, { menu_date: todayInJapan(), needs_consent: true });

  await page.goto("/");
  await expect(page.locator(".TodayMenuConsent")).toHaveCount(0);
  await page.locator(".TodayMenuStart").click();
  await expect(page.locator(".TodayMenuConsent")).toBeVisible();
  expect(mock.requests).toBe(0);
});

test("次の一回で月額が上がる人には、ホームで押しても、額を見せてから頼ませる", async ({ page }) => {
  await ensureRegistered(page);
  const mock = await mockTodayMenu(page, {
    menu_date: todayInJapan(),
    can_request: true,
    funding: "subscription",
    free_remaining: 0,
    raises_to_usd: 2,
  });

  await page.goto("/");
  await page.locator(".TodayMenuStart").click();
  const panel = page.locator(".TodayMenu");
  await expect(panel.locator(".AiFundingNote")).toContainText("今月の月額が $2 になります");
  expect(mock.requests).toBe(0);

  await panel.getByRole("button", { name: "AI に書いてもらう" }).click();
  await expect(panel.getByRole("status")).toBeVisible();
  expect(mock.requests).toBe(1);
});

test("ホームの控えが昨日の分なら、押す前に戻す", async ({ page }) => {
  await ensureRegistered(page);
  const old = "2026-01-04";
  const mock = await mockTodayMenu(page, {
    menu_date: old,
    menu: { menu_date: old, body: "前の日の本文", author: "Claude", updated_at: `${old}T00:00:00Z` },
    status: "done",
  });
  await page.goto("/today-menu");
  await expect(page.locator(".TodayMenuText")).toHaveText("前の日の本文");

  mock.state = { ...NO_MENU, menu_date: todayInJapan(), can_request: true };
  await page.goto("/");
  await expect(page.locator(".TodayMenuStart")).toBeVisible();
  await expect(page.locator(".TodayMenuText")).toHaveCount(0);
});

test("本文を見出しごとに分け、練習の流れは順番に並べ、読み取れない行も残す", async ({ page }) => {
  await ensureRegistered(page);
  await mockTodayMenu(page, {
    menu: {
      menu_date: NO_MENU.menu_date,
      body: [
        "見出しの前の文",
        "【今日の目標】",
        "・M を 0 本にします。",
        "",
        "【練習の流れ】",
        "・近射 5m で 20 本。張り合いだけを見ます。",
        "・70m で 36 本",
        "箇条書きでない行",
        "【メモ】",
        "・知らない見出し",
      ].join("\n"),
      author: "Claude",
      updated_at: "2026-01-05T00:00:00Z",
    },
  });

  await page.goto("/today-menu");
  const sections = page.locator(".TodayMenuText .menu-section");
  await expect(sections).toHaveCount(4);
  await expect(sections.nth(0)).toHaveText("見出しの前の文");
  await expect(sections.nth(1).getByRole("listitem")).toHaveText(["M を 0 本にします。"]);
  await expect(sections.nth(2).locator("ol > li")).toHaveCount(2);
  await expect(sections.nth(2).locator(".menu-flow-lead")).toHaveText(["近射 5m で 20 本", "70m で 36 本"]);
  await expect(sections.nth(2).locator(".menu-flow-detail")).toHaveText(["張り合いだけを見ます。"]);
  await expect(sections.nth(2)).toContainText("箇条書きでない行");
  await expect(sections.nth(3).getByRole("heading", { name: "メモ" })).toBeVisible();
});

test("画面から頼めない人には、頼むボタンを出さず、自分の AI への頼み方を出す", async ({ page }) => {
  await ensureRegistered(page);
  const mock = await mockTodayMenu(page, {});

  await page.goto("/today-menu");

  const panel = page.locator(".TodayMenu");
  await expect(panel.locator(".TodayMenuHowTo")).toContainText("今日のメニューを書いて");
  await expect(panel.getByRole("button")).toHaveCount(0);
  expect(mock.requests).toBe(0);
});

test("同意がまだなら書かせず、設定へ案内する", async ({ page }) => {
  await ensureRegistered(page);
  const mock = await mockTodayMenu(page, { needs_consent: true });
  await page.route("**/api/v1/users/me/ai", (route) =>
    route.fulfill({
      json: {
        consented: route.request().method() === "PUT",
        complimentary: false,
        free_limit: 10,
        free_remaining: 10,
        organization_subscribes: false,
        billing: NO_BILLING,
      },
    }),
  );

  await page.goto("/today-menu");
  await expect(page.locator(".TodayMenuConsent")).toContainText("あと 10 回");
  // 自分の AI に頼む分には、同意は要らない
  await expect(page.locator(".TodayMenuHowTo")).toBeVisible();
  expect(mock.requests).toBe(0);

  await page.locator(".TodayMenuConsent").getByRole("link").click();
  const consent = page.locator(".AiConsent");
  await expect(consent).toContainText("Anthropic");
  await consent.getByRole("button", { name: "同意して使う" }).click();
  await expect(consent.getByRole("button", { name: "同意を取り消す" })).toBeVisible();
});

test("無料で開けてある人でも、開いただけでは書かせず、ボタンで頼むと、開き直さなくても出る", async ({ page }) => {
  await ensureRegistered(page);
  const mock = await mockTodayMenu(page, { can_request: true, funding: "complimentary" });

  await page.goto("/today-menu");
  const panel = page.locator(".TodayMenu");
  const write = panel.getByRole("button", { name: "AI に書いてもらう" });
  await expect(write).toBeVisible();
  // 回数を数えない人には、残りを出さない
  await expect(panel.locator(".AiFundingNote")).toHaveCount(0);
  expect(mock.requests).toBe(0);

  await write.click();
  await expect(panel.getByRole("status")).toContainText("AI が今日のメニューを書いています");
  await expect(panel.locator(".TodayMenuHowTo")).toHaveCount(0);

  mock.state = {
    ...mock.state,
    menu: {
      menu_date: NO_MENU.menu_date,
      body: "頼んだ本文",
      author: "Claude",
      updated_at: "2026-01-05T00:00:00Z",
    },
    status: "done",
  };
  await expect(panel.locator(".TodayMenuText")).toHaveText("頼んだ本文");
  await expect(panel.getByRole("status")).toHaveCount(0);

  // 一日一つ。書けたら、頼むボタンはもう出さない
  await expect(panel.getByRole("button")).toHaveCount(0);
});

test("前の日までのメニューを日付順に並べ、押すと本文を開き、続きも読める", async ({ page }) => {
  await ensureRegistered(page);
  const past = Array.from({ length: 31 }, (_, index) => {
    const date = new Date(Date.UTC(2026, 0, 4 - index)).toISOString().slice(0, 10);
    return {
      menu_date: date,
      body: `【今日の目標】\n・目標 ${date}\n【練習の流れ】\n・18m で 30 本`,
      author: "Claude",
      updated_at: `${date}T00:00:00Z`,
    };
  });
  await mockTodayMenu(page, {}, past);

  await page.goto("/today-menu");
  const items = page.locator(".PastMenu");
  await expect(items).toHaveCount(30);
  await expect(items.first().locator("summary")).toContainText("1月4日");
  await expect(items.first().locator("summary")).toContainText("目標 2026-01-04");
  await expect(items.first().locator(".TodayMenuText")).toBeHidden();

  await items.first().locator("summary").click();
  await expect(items.first().locator(".TodayMenuText")).toContainText("18m で 30 本");

  const more = page.getByRole("button", { name: "もっと見る" });
  await more.click();
  await expect(items).toHaveCount(31);
  await expect(items.last().locator("summary")).toContainText("目標 2025-12-05");
  await expect(more).toHaveCount(0);
  // 開いた分は開いたまま
  await expect(items.first().locator(".TodayMenuText")).toBeVisible();
});

test("前の日までのメニューが無ければ、見出しも出さない", async ({ page }) => {
  await ensureRegistered(page);
  await mockTodayMenu(page, {});

  await page.goto("/today-menu");
  await expect(page.locator(".TodayMenu")).toBeVisible();
  await expect(page.locator(".PastMenus")).toHaveCount(0);
});

test("無料枠の人には、残りの回数を添えたボタンを出す", async ({ page }) => {
  await ensureRegistered(page);
  const mock = await mockTodayMenu(page, { can_request: true, free_remaining: 4 });

  await page.goto("/today-menu");
  await expect(page.locator(".AiFundingNote")).toContainText("あと 4 回");
  await expect(page.getByRole("button", { name: "AI に書いてもらう" })).toBeVisible();
  expect(mock.requests).toBe(0);
});

test("次の一回で月額が上がる人には、頼む前にその額を知らせる", async ({ page }) => {
  await ensureRegistered(page);
  await mockTodayMenu(page, {
    can_request: true,
    funding: "subscription",
    free_remaining: 0,
    raises_to_usd: 2,
  });

  await page.goto("/today-menu");
  await expect(page.locator(".AiFundingNote")).toContainText("今月の月額が $2 になります");
  await expect(page.getByRole("button", { name: "AI に書いてもらう" })).toBeVisible();
});

test("使える分を使い切ったら、ボタンの代わりに設定への案内を出す", async ({ page }) => {
  await ensureRegistered(page);
  await mockTodayMenu(page, { funding: null, free_remaining: 0, limit_reached: true });

  await page.goto("/today-menu");
  const panel = page.locator(".TodayMenu");
  await expect(panel.locator(".AiLimitReached")).toContainText("使い切りました");
  await expect(panel.locator(".AiLimitReached").getByRole("link")).toHaveAttribute("href", "/settings#ai");
  await expect(panel.getByRole("button")).toHaveCount(0);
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

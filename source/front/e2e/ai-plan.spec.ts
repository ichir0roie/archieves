import { expect, test } from "@playwright/test";
import { ensureRegistered } from "./ensureRegistered";

// 利用者は E2E で共通なので、本人の状態は変えずに API の応答を差し替え、画面だけを確かめる
// (額の計算は source/back の tests/test_ai_billing.py・test_finances.py)
const PRICE = {
  free_uses: 10,
  tiers: [
    { max_uses: 15, monthly_usd: 1 },
    { max_uses: 30, monthly_usd: 2 },
    { max_uses: null, monthly_usd: 5 },
  ],
  max_comments_per_day: 10,
  max_menus_per_day: 3,
};

test("条件を確かめて月額の上限を選び、サブスクを申し込み、解約し、解約をやめられる", async ({ page }) => {
  await ensureRegistered(page);
  let plan: object | null = null;
  const setting = () => ({
    consented: true,
    complimentary: false,
    free_limit: 10,
    free_remaining: 0,
    organization_subscribes: false,
    billing: { accepts_subscription: true, price: PRICE, plan, invoices: [] },
  });
  await page.route("**/api/v1/users/me/ai", (route) => route.fulfill({ json: setting() }));
  await page.route("**/api/v1/users/me/ai/subscription", (route) => {
    const isEnding = route.request().method() === "DELETE";
    plan = {
      month: "2026-01",
      user_count: 1,
      uses: 12,
      max_usd: isEnding ? 2 : route.request().postDataJSON().max_usd,
      total_usd: 1,
      is_ending: isEnding,
    };
    return route.fulfill({ json: setting() });
  });

  await page.goto("/settings#ai");
  await expect(page.locator(".AiAllowance")).toContainText("あと 0 回");
  const panel = page.locator(".AiPlan");
  await panel.getByRole("button", { name: "月額 $1 から申し込む" }).click();

  const dialog = page.getByRole("dialog", { name: "AI のサブスク" });
  await expect(dialog.locator(".AiPlanTerms")).toContainText("解約");
  // 上限は本人が選ぶ。選ぶまで申し込めない
  const subscribe = dialog.getByRole("button", { name: "申し込む", exact: true });
  await expect(subscribe).toBeDisabled();
  await dialog.getByRole("button", { name: /月 30 回まで/ }).click();
  await subscribe.click();

  await expect(dialog).toHaveCount(0);
  await expect(panel.locator(".amounts")).toContainText("12 回");
  await expect(panel.locator(".amounts")).toContainText("$2 (月 30 回まで)");

  await panel.getByRole("button", { name: "サブスクを解約する" }).click();
  await page
    .getByRole("dialog", { name: "サブスクを解約する" })
    .getByRole("button", { name: "サブスクを解約する" })
    .click();
  await expect(panel).toContainText("2026年1月の終わりまで使えます");

  await panel.getByRole("button", { name: "解約をやめて続ける" }).click();
  await page
    .getByRole("dialog", { name: "月額の上限を変える" })
    .getByRole("button", { name: "解約をやめて続ける" })
    .click();
  await expect(panel.getByRole("button", { name: "サブスクを解約する" })).toBeVisible();
});

test("申し込みを受け付けていないときと、無料で使える人には、サブスクを出さない", async ({ page }) => {
  await ensureRegistered(page);
  await page.route("**/api/v1/users/me/ai", (route) =>
    route.fulfill({
      json: {
        consented: true,
        complimentary: true,
        free_limit: 10,
        free_remaining: 10,
        organization_subscribes: false,
        billing: { accepts_subscription: false, price: PRICE, plan: null, invoices: [] },
      },
    }),
  );

  await page.goto("/settings#ai");
  await expect(page.locator(".AiAllowance")).toContainText("回数を気にせず");
  await expect(page.locator(".AiPlan")).toHaveCount(0);
});

test("設定から運営の収支を開き、確かめてからおひねりを足せる", async ({ page }) => {
  await ensureRegistered(page);
  let tipped = 0;
  const finances = () => ({
    months: [
      {
        month: "2026-01",
        subscription_usd: 10,
        tip_usd: 3,
        ai_usd: 1.2,
        aws_usd: 24.24,
        fee_usd: 0.82,
        maintenance_usd: 0,
        balance_usd: -13.26,
      },
    ],
    accepts_tips: true,
    my_tip_usd: tipped,
  });
  await page.route("**/api/v1/finances", (route) => route.fulfill({ json: finances() }));
  await page.route("**/api/v1/users/me/tips", (route) => {
    tipped += route.request().postDataJSON().amount_usd;
    return route.fulfill({ json: finances() });
  });

  await page.goto("/settings");
  await page.getByRole("link", { name: "運営の収支", exact: true }).click();
  await expect(page.locator(".FinanceMonth")).toContainText("足りなかった額-$13.26");

  const tip = page.locator(".TipPanel");
  await tip.getByRole("button", { name: "$3", exact: true }).click();
  const dialog = page.getByRole("dialog", { name: "おひねり" });
  await expect(dialog).toContainText("おひねり $3 を足します");
  expect(tipped).toBe(0);
  await dialog.getByRole("button", { name: "おひねりを足す" }).click();
  await expect(tip).toContainText("今月のおひねり $3");
});

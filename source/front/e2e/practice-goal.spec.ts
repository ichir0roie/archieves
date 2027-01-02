import { expect, test, type Page } from "@playwright/test";
import { ensureRegistered } from "./ensureRegistered";
import { recordGame } from "./recordGame";

// 練習の目標: 週の本数を決めると、ホームに今週・今月の本数が出る。決めていない人には何も出さない

test.describe.configure({ mode: "serial" });

test.beforeEach(async ({ page }) => {
  await ensureRegistered(page);
  await setGoal(page, null);
});

test.afterEach(async ({ page }) => {
  await setGoal(page, null);
});

async function setGoal(page: Page, weeklyArrows: number | null) {
  const response = await page.request.put("/api/v1/practice-goal", {
    data: { weekly_arrows: weeklyArrows },
  });
  expect(response.ok()).toBeTruthy();
}

async function readGoal(page: Page) {
  return (await (await page.request.get("/api/v1/practice-goal")).json()) as {
    week: { arrows: number };
    month: { goal: number | null };
  };
}

async function arrowsThisWeek(page: Page): Promise<number> {
  return (await readGoal(page)).week.arrows;
}

test("a weekly goal shows this week and this month on the home screen", async ({ page }) => {
  await page.goto("/");
  await expect(page.locator(".HomeMenu")).toBeVisible();
  await expect(page.locator(".PracticeGoalCard")).toHaveCount(0);

  await page.locator(".HomeMenu").getByRole("link", { name: "練習の目標" }).click();
  await expect(page).toHaveURL(/\/goal$/);
  await expect(page.getByRole("button", { name: "この目標にする" })).toBeDisabled();
  await page.getByLabel("1週間の本数").fill("5000");
  const now = new Date();
  const days = new Date(now.getFullYear(), now.getMonth() + 1, 0).getDate();
  const monthly = Math.round((5000 * days) / 7);
  await expect(page.locator(".GoalForm")).toContainText(`今月の目標は ${monthly}本になります`);
  await page.getByRole("button", { name: "この目標にする" }).click();
  await expect(page.locator(".GoalStatus .GoalWeek")).toContainText("/ 5000本");
  // 月は API が日本時間で決めるので、端末の時計から出した値とは比べない
  const { month } = await readGoal(page);
  await expect(page.locator(".GoalStatus .GoalMonth")).toContainText(`/ ${month.goal}本`);

  await page.goto("/");
  const card = page.locator(".PracticeGoalCard");
  await expect(card.locator(".GoalWeek")).toContainText("/ 5000本");
  await expect(card.locator(".GoalRemaining")).toContainText("あと");
  await card.click();
  await expect(page).toHaveURL(/\/goal$/);
});

test("recorded arrows count toward the goal and reaching it is shown", async ({ page }) => {
  const before = await arrowsThisWeek(page);
  await recordGame(page);
  const after = await arrowsThisWeek(page);
  expect(after).toBeGreaterThan(before);
  await setGoal(page, after);

  await page.goto("/goal");
  const status = page.locator(".GoalStatus");
  await expect(status.locator(".GoalWeek .value")).toHaveText(String(after));
  await expect(status).toContainText("今週の目標を達成しました");
  await expect(status.locator(".GoalStreak")).toContainText("週連続で達成中");
  await expect(page.locator(".WeekBar")).toHaveCount(12);
  await page.getByText("数字で見る").click();
  await expect(page.locator(".GoalTable tbody tr").first()).toContainText("達成");
});

test("stopping the goal takes it off the home screen", async ({ page }) => {
  await setGoal(page, 100);
  await page.goto("/goal");
  await page.getByRole("button", { name: "目標をやめる" }).click();
  await expect(page.locator(".GoalStatus")).toHaveCount(0);
  await expect(page.getByLabel("1週間の本数")).toHaveValue("");

  await page.goto("/");
  await expect(page.locator(".HomeMenu")).toBeVisible();
  await expect(page.locator(".PracticeGoalCard")).toHaveCount(0);
});

test("the home screen keeps the last count when the goal fails to load", async ({ page }) => {
  await setGoal(page, 5000);
  await page.goto("/goal");
  await expect(page.locator(".GoalStatus")).toBeVisible();

  await page.route("**/api/v1/practice-goal", (route) =>
    route.fulfill({ status: 500, json: { detail: "broken" } }),
  );
  await page.goto("/");

  await expect(page.locator(".PracticeGoalCard .GoalWeek")).toContainText("/ 5000本");
  await expect(page.locator(".HomeStart")).toBeVisible();
});

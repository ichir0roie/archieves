import { expect, test, type Page } from "@playwright/test";
import { ensureRegistered } from "./ensureRegistered";
import { recordGame } from "./recordGame";

// 改善のための分析(docs/analysis-methods.md): 統計の画面で、点の内訳・矢の集まり方・エンドの順・状況ごとの平均を見る

test.beforeEach(async ({ page }) => {
  await ensureRegistered(page);
});

const GROUP = {
  bow_type: "barebow",
  distance_m: 30,
  target_type: "80cm",
  arrow_count: 60,
  average_score: 7.25,
  positioned_count: 60,
  center_x_cm: 3.2,
  center_y_cm: -4.1,
  spread_cm: 9.5,
  is_off_center: true,
};

const NO_POSITION = { center_x_cm: null, center_y_cm: null, spread_cm: null, is_off_center: null };

const ANALYSIS = {
  arrow_count: 100,
  distribution: [11, 10, 9, 8, 7, 6, 5, 4, 3, 2, 1, 0].map((score) => ({
    score,
    count: { 11: 5, 9: 20, 8: 50, 0: 25 }[score] ?? 0,
  })),
  groups: [
    GROUP,
    { ...GROUP, distance_m: 50, is_off_center: false },
    { ...GROUP, distance_m: 18, positioned_count: 4, is_off_center: null },
    { ...GROUP, distance_m: 70, positioned_count: 0, ...NO_POSITION },
  ],
  steadiness: [{ end_size: 6, end_count: 12, average: 43.25, lower: 40.5, upper: 47 }],
  by_end: [
    { number: 1, arrow_count: 50, average_score: 8.1 },
    { number: 2, arrow_count: 50, average_score: 7.4 },
  ],
  halves: { first: 8.1, second: 7.4 },
  conditions: [
    { condition: "wind_speed", value: "calm", game_count: 2, arrow_count: 60, average_score: 8.2 },
    { condition: "wind_speed", value: "strong", game_count: 1, arrow_count: 40, average_score: 7.1 },
    // 一つの値しか無い状況は、比べられないので出さない
    { condition: "weather", value: "sunny", game_count: 3, arrow_count: 100, average_score: 7.7 },
  ],
};

/** 共有の db に何の記録があるかに依らず、読み方の文を確かめる */
async function showAnalysis(page: Page, analysis: object) {
  await page.route("**/api/v1/statistics/analysis*", (route) => route.fulfill({ json: analysis }));
  await page.goto("/analysis");
  await expect(page.getByText("読み込み中...")).toHaveCount(0);
}

test("the statistics screen analyses the recorded arrows", async ({ page }) => {
  await recordGame(page, { score: "9" });
  await page.goto("/analysis");

  const distribution = page.locator(".AnalysisDistribution");
  await expect(distribution.locator("li")).toHaveCount(12);
  await expect(distribution).toContainText("%");
  await expect(page.locator(".ArrowGroupCard").first()).toContainText("m・");
  await expect(page.locator(".AnalysisSteadiness")).toContainText("本のエンド");
  await expect(page.locator(".ScoreTrendChart")).toContainText("直近5日ぶんの平均");
});

test("each group says whether to work on the sight", async ({ page }) => {
  await showAnalysis(page, ANALYSIS);
  const card = (distance: number) => page.locator(`.ArrowGroupCard[data-distance="${distance}"]`);

  await expect(card(30)).toContainText("ベアボウ・30m・80cm");
  await expect(card(30).locator(".GroupCenter")).toHaveText("右に3.2cm・上に4.1cm");
  await expect(card(30).locator(".GroupSpread")).toContainText("半径9.5cm");
  await expect(card(30).locator(".GroupReading")).toContainText("照準を直すと");
  await expect(card(50).locator(".GroupReading")).toContainText("照準はこのまま");
  await expect(card(18).locator(".GroupReading")).toContainText("4本なので、ずれはまだ読めません");
  await expect(card(70)).toContainText("位置を記録した矢がありません");
});

test("ends and conditions are compared by the average per arrow", async ({ page }) => {
  await showAnalysis(page, ANALYSIS);

  await expect(page.locator(".AnalysisSteadiness")).toContainText("40.5〜47点");
  await expect(page.locator(".AnalysisHalves")).toHaveText("前半 8.10点、後半 7.40点");
  await expect(page.locator(".AnalysisByEnd li")).toHaveCount(2);
  const conditions = page.locator(".AnalysisByCondition [data-condition]");
  await expect(conditions).toHaveCount(1);
  await expect(conditions).toContainText("風の強さ");
  await expect(conditions.locator("li").first()).toContainText("無風");
});

test("no analysis is shown without arrows", async ({ page }) => {
  await showAnalysis(page, {
    arrow_count: 0,
    distribution: [],
    groups: [],
    steadiness: [],
    by_end: [],
    halves: null,
    conditions: [],
  });

  await expect(page.locator(".stat-card").first()).toBeVisible();
  await expect(page.locator(".analysis-section")).toHaveCount(0);
});

test("the statistics screen fits a phone without scrolling sideways", async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 740 });
  await showAnalysis(page, ANALYSIS);
  await expect(page.locator(".AnalysisByCondition")).toBeVisible();

  const overflow = await page
    .locator("main")
    .evaluate((main) => main.scrollWidth - main.clientWidth);
  expect(overflow).toBeLessThanOrEqual(0);
});

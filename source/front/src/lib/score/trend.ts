import type { EndScoreSummary, RoundScoreSummary } from "@/lib/api";

export type TrendAxis = "round" | "end" | "point";

/** グラフの 1 点。`value` はその日の平均、`count` は平均を取った件数。 */
export type TrendPoint = {
  date: string;
  value: number;
  count: number;
  /** その日までの、記録のある直近 SMOOTHING_DAYS 日ぶんの平均。一日の良し悪しを均して、流れを見る */
  smoothed: number;
};

/** docs/analysis-methods.md の「点数の推移」と揃える */
export const SMOOTHING_DAYS = 5;

/**
 * 日ごとの平均。ゲームごとの合計だとラウンド数・エンド数の違いで値が飛ぶので、
 * 1 ラウンド・1 エンド・1 本あたりに均して並べる。
 */
export function dailyTrend(
  axis: TrendAxis,
  rounds: ReadonlyArray<RoundScoreSummary>,
  ends: ReadonlyArray<EndScoreSummary>,
): TrendPoint[] {
  const byDate = new Map<string, { sum: number; denominator: number; count: number }>();
  const add = (date: string, sum: number, denominator: number) => {
    const acc = byDate.get(date) ?? { sum: 0, denominator: 0, count: 0 };
    acc.sum += sum;
    acc.denominator += denominator;
    acc.count += 1;
    byDate.set(date, acc);
  };
  if (axis === "end") {
    ends.forEach((e) => add(e.recorded_at, e.total_score, 1));
  } else if (axis === "round") {
    rounds.forEach((r) => add(r.recorded_at, r.total_score, 1));
  } else {
    // 1 本平均は本数で重みを付ける(本数の少ないラウンドに引っ張られない)
    rounds.filter((r) => r.arrow_count > 0).forEach((r) => add(r.recorded_at, r.total_score, r.arrow_count));
  }
  const days = [...byDate.entries()].sort(([a], [b]) => a.localeCompare(b));
  return days.map(([date, acc], index) => {
    const recent = days.slice(Math.max(0, index - SMOOTHING_DAYS + 1), index + 1);
    const sum = recent.reduce((total, [, day]) => total + day.sum, 0);
    const denominator = recent.reduce((total, [, day]) => total + day.denominator, 0);
    return {
      date,
      value: acc.sum / acc.denominator,
      count: acc.count,
      smoothed: sum / denominator,
    };
  });
}

const STEP_FACTORS = [1, 2, 5, 10];
const TICK_INTERVALS = 4;

/**
 * 縦軸の目盛り。値の動く範囲だけを、きりのよい刻みで挟む(0 から描くと、練習の良し悪しの差が
 * 線の太さに埋もれる)。点は負にならないので、0 より下には伸ばさない
 */
export function axisTicks(values: ReadonlyArray<number>): number[] {
  const min = Math.min(...values);
  const max = Math.max(...values);
  // 値が一つ・ほとんど同じでも、軸の幅をつぶさない
  const span = Math.max(max - min, max * 0.05, 0.4);
  const magnitude = Math.pow(10, Math.floor(Math.log10(span / TICK_INTERVALS)));
  const step = magnitude * STEP_FACTORS.find((factor) => factor * magnitude * TICK_INTERVALS >= span)!;
  const first = Math.max(0, Math.floor(min / step));
  const last = Math.max(first + 1, Math.ceil(max / step));
  // 刻みの倍数から作り、足し算の誤差をためない
  return Array.from({ length: last - first + 1 }, (_, index) =>
    Number(((first + index) * step).toFixed(6)),
  );
}

import type { ArrowGroup, ConditionScore, EndOrderScore, ScoreCount } from "@/lib/api";
import { MISS_SCORE, resolveTargetType, X_SCORE } from "./scoreConfig";

/** 矢の集まりの中心と半径を、的の直径に対する割合(左上が 0、中心が 0.5)に直す。位置が無ければ null */
export function groupOnTarget(group: ArrowGroup): { x: number; y: number; radius: number } | null {
  if (group.center_x_cm === null || group.center_y_cm === null || group.spread_cm === null) return null;
  const { sizeCm } = resolveTargetType(group.target_type);
  return {
    x: 0.5 + group.center_x_cm / sizeCm,
    y: 0.5 + group.center_y_cm / sizeCm,
    radius: group.spread_cm / sizeCm,
  };
}

/** 点数表の文字。11 は X、0 は M */
export function scoreLabel(score: number): string {
  if (score >= X_SCORE) return "X";
  if (score <= MISS_SCORE) return "M";
  return String(score);
}

export function arrowPercent(count: number, total: number): number {
  return total === 0 ? 0 : (count / total) * 100;
}

/** いちばん多い点の本数。棒の長さの基準にする */
export function maxCount(distribution: ReadonlyArray<ScoreCount>): number {
  return Math.max(...distribution.map((row) => row.count), 1);
}

export type ConditionComparison = {
  condition: ConditionScore["condition"];
  rows: Array<ConditionScore>;
};

/** 状況ごとの平均を、状況の種類でまとめる。一つの値しか無い状況は、比べられないので出さない */
export function comparableConditions(rows: ReadonlyArray<ConditionScore>): Array<ConditionComparison> {
  const byCondition = new Map<ConditionScore["condition"], Array<ConditionScore>>();
  for (const row of rows) {
    byCondition.set(row.condition, [...(byCondition.get(row.condition) ?? []), row]);
  }
  return [...byCondition.entries()]
    .filter(([, values]) => values.length > 1)
    .map(([condition, values]) => ({ condition, rows: values }));
}

/** 一エンドしか無ければ、順番ごとに比べられない */
export function hasEndOrder(byEnd: ReadonlyArray<EndOrderScore>): boolean {
  return byEnd.length > 1;
}

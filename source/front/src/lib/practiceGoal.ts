import { toDateOnly } from "@/lib/toDateOnly";

/** 週の目標の上限。バックエンドの app/core/practice_goals.py と揃える */
export const MAX_WEEKLY_ARROWS = 5000;

const DAY_MS = 24 * 60 * 60 * 1000;

/** 週の目標を、今月の日数に延ばした本数。月の目標は API が同じ式で返す。これは入力の途中に見せるためのもの */
export function monthlyArrows(weeklyArrows: number, today: Date): number {
  const days = new Date(today.getFullYear(), today.getMonth() + 1, 0).getDate();
  return Math.round((weeklyArrows * days) / 7);
}

/** 終わりの日(yyyy-mm-dd)までの、今日を含めた日数。過ぎていれば 0 */
export function daysLeft(end: string, today: Date): number {
  return Math.max(0, Math.round((Date.parse(end) - Date.parse(toDateOnly(today))) / DAY_MS) + 1);
}

/** 目標に対する割合(%)。超えたら 100 で止める */
export function goalPercent(arrows: number, goal: number): number {
  return Math.min(100, (arrows / goal) * 100);
}

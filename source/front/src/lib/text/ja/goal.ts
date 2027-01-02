import { terms as t } from "./terms";

/** 練習の目標(app/goal/page.tsx)と、ホームの今週の目標。 */
export const goal = {
  title: "練習の目標",
  description: `週に射つ本数を決めると、今週と今月の本数が${t.home}に出ます。数えるのは、${t.game}に${t.record}した${t.arrow}です。`,
  cardLabel: "練習の目標を見る",
  thisWeek: "今週の本数",
  ofGoal: (goal: number) => `/ ${goal}${t.unit.arrow}`,
  remaining: (arrows: number, days: number) => `あと${arrows}${t.unit.arrow}・残り${days}日`,
  achieved: "今週の目標を達成しました",
  month: (arrows: number, goal: number) => `今月 ${arrows} / ${goal}${t.unit.arrow}`,
  streak: (weeks: number) => `${weeks}週連続で達成中`,
  nextStreak: (weeks: number) => `今週も達成すると${weeks}週連続です`,
  weekly: "1週間の本数",
  monthlyHint: (arrows: number) => `今月の目標は ${arrows}${t.unit.arrow}になります`,
  changeHint: "週は月曜から日曜までです。変えると今週から効き、前の週の達成は変わりません。",
  save: "この目標にする",
  stop: "目標をやめる",
  history: "週ごとの本数",
  bestStreak: "いちばん長い連続",
  achievedWeeks: "達成した週",
  weeks: (count: number) => `${count}週`,
  date: (date: string) => {
    const [, month, day] = date.split("-");
    return `${Number(month)}/${Number(day)}`;
  },
  chart: {
    ariaLabel: "直近12週の、週ごとの本数の棒グラフ",
    barTitle: (start: string, arrows: number, goal: number | null) =>
      `${start} からの週\n${arrows}${t.unit.arrow}${goal === null ? "" : `(目標 ${goal}${t.unit.arrow})`}`,
    thisWeek: "今週",
    goalKey: "線は、その週の目標です",
  },
  table: {
    show: "数字で見る",
    week: "週",
    arrows: "本数",
    goal: "目標",
    from: (start: string) => `${start} から`,
    achieved: "達成",
  },
};

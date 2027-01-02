import type { goal as ja } from "../ja/goal";

const plural = (count: number, unit: string) => `${count} ${unit}${count === 1 ? "" : "s"}`;

/** Practice goal (app/goal/page.tsx) and this week's goal on the home screen. */
export const goal: typeof ja = {
  title: "Practice goal",
  description:
    "Set how many arrows to shoot in a week, and the home screen shows your count for this week and month. Only arrows recorded in games are counted.",
  cardLabel: "See the practice goal",
  thisWeek: "Arrows this week",
  ofGoal: (goal: number) => `/ ${goal}`,
  remaining: (arrows: number, days: number) => `${plural(arrows, "arrow")} to go, ${plural(days, "day")} left`,
  achieved: "You reached this week's goal",
  month: (arrows: number, goal: number) => `This month ${arrows} / ${goal}`,
  streak: (weeks: number) => `${plural(weeks, "week")} in a row`,
  nextStreak: (weeks: number) => `Reach it this week for ${plural(weeks, "week")} in a row`,
  weekly: "Arrows per week",
  monthlyHint: (arrows: number) => `This month's goal becomes ${arrows}`,
  changeHint:
    "A week runs from Monday to Sunday. A change applies from this week and leaves earlier weeks as they were.",
  save: "Set this goal",
  stop: "Stop the goal",
  history: "Arrows by week",
  bestStreak: "Longest streak",
  achievedWeeks: "Weeks achieved",
  weeks: (count: number) => plural(count, "week"),
  date: (date: string) => {
    const [, month, day] = date.split("-");
    return `${Number(month)}/${Number(day)}`;
  },
  chart: {
    ariaLabel: "Bar chart of arrows per week for the last 12 weeks",
    barTitle: (start: string, arrows: number, goal: number | null) =>
      `Week of ${start}\n${plural(arrows, "arrow")}${goal === null ? "" : ` (goal ${goal})`}`,
    thisWeek: "Now",
    goalKey: "The line is that week's goal",
  },
  table: {
    show: "See the numbers",
    week: "Week",
    arrows: "Arrows",
    goal: "Goal",
    from: (start: string) => `From ${start}`,
    achieved: "Reached",
  },
};

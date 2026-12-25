import type { PracticeGoalRead } from "@/lib/api";
import { daysLeft, goalPercent } from "@/lib/practiceGoal";
import { useT } from "@/lib/text";

/** 今週・今月の本数と目標、続けて達成している週の数。目標を決めていなければ何も出さない */
export default function PracticeGoalProgress({ goal }: { goal: PracticeGoalRead }) {
  const T = useT();
  const { week, month } = goal;
  if (week.goal === null || month.goal === null) return null;
  const achieved = week.arrows >= week.goal;

  return (
    <div className="PracticeGoalProgress goal-progress">
      <div className="goal-head">
        <span className="section-label">{T.goal.thisWeek}</span>
        {goal.streak_weeks > 0 && (
          <span className="GoalStreak goal-streak">{T.goal.streak(goal.streak_weeks)}</span>
        )}
      </div>
      <div className="GoalWeek goal-count">
        <span className="value">{week.arrows}</span>
        <span className="muted">{T.goal.ofGoal(week.goal)}</span>
      </div>
      {/* 本数は文字で出しているので、棒は読み上げない */}
      <div
        className="goal-bar"
        aria-hidden="true"
      >
        <div
          className={achieved ? "fill achieved" : "fill"}
          style={{ width: `${goalPercent(week.arrows, week.goal)}%` }}
        />
      </div>
      <div className="GoalRemaining small">
        {achieved
          ? T.goal.achieved
          : T.goal.remaining(week.goal - week.arrows, daysLeft(week.end, new Date()))}
      </div>
      <div className="GoalMonth muted small">{T.goal.month(month.arrows, month.goal)}</div>
    </div>
  );
}

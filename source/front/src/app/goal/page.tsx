"use client";

import { useState } from "react";
import ApiErrorAlert from "@/components/ApiErrorAlert";
import BackButton from "@/components/BackButton";
import IntegerField, { parseInteger } from "@/components/IntegerField";
import PageHeader from "@/components/PageHeader";
import PracticeGoalProgress from "@/components/PracticeGoalProgress";
import WeeklyArrowsChart from "@/components/WeeklyArrowsChart";
import { useLoad } from "@/hooks/useLoad";
import {
  getPracticeGoal,
  savePracticeGoal,
  toErrorDetails,
  type ErrorDetails,
  type PracticeGoalRead,
} from "@/lib/api";
import { getCurrentUser } from "@/lib/auth/currentUser";
import { MAX_WEEKLY_ARROWS, monthlyArrows } from "@/lib/practiceGoal";
import { savePracticeGoalCache } from "@/lib/storage";
import { useT } from "@/lib/text";

/** ホームは、この控えがあるときだけ目標を出す(hooks/usePracticeGoal.ts) */
async function keep(goal: PracticeGoalRead): Promise<PracticeGoalRead> {
  const { userId } = await getCurrentUser();
  savePracticeGoalCache(userId, goal);
  return goal;
}

/** 練習の目標。週の射数を決めて、今週・今月の本数と、続けて達成した週を見る */
export default function Page() {
  const T = useT();
  const loaded = useLoad(async () => keep(await getPracticeGoal()), []);
  // 保存したあとの値。保存の応答をそのまま使い、読み直さない
  const [saved, setSaved] = useState<PracticeGoalRead | null>(null);
  const goal = saved ?? loaded.data;

  return (
    <div className="page">
      <PageHeader title={T.goal.title} />
      <p className="game-note muted small">{T.goal.description}</p>
      {loaded.error && <ApiErrorAlert error={loaded.error} />}
      {loaded.loading && !goal && <p className="status empty">{T.loading}</p>}
      {goal && (
        <>
          {goal.weekly_arrows !== null && (
            <section className="GoalStatus panel stack">
              <PracticeGoalProgress goal={goal} />
              <NextStreak goal={goal} />
            </section>
          )}
          <GoalForm
            // 目標を変えた・やめたら、欄を新しい目標に合わせ直す
            key={goal.weekly_arrows}
            weeklyArrows={goal.weekly_arrows}
            onSaved={setSaved}
          />
          <GoalHistory goal={goal} />
        </>
      )}
      <BackButton />
    </div>
  );
}

/** 今週も達成すると続く週の数。続いていて、今週がまだのときだけ */
function NextStreak({ goal }: { goal: PracticeGoalRead }) {
  const T = useT();
  const thisWeek = goal.recent_weeks[goal.recent_weeks.length - 1];
  if (goal.streak_weeks === 0 || thisWeek.achieved) return null;
  return <p className="GoalNextStreak small">{T.goal.nextStreak(goal.streak_weeks + 1)}</p>;
}

function GoalForm({
  weeklyArrows,
  onSaved,
}: {
  weeklyArrows: number | null;
  onSaved: (goal: PracticeGoalRead) => void;
}) {
  const T = useT();
  const [text, setText] = useState(weeklyArrows === null ? "" : String(weeklyArrows));
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<ErrorDetails | null>(null);
  const value = parseInteger(text, 1, MAX_WEEKLY_ARROWS);

  async function save(next: number | null) {
    setSaving(true);
    setError(null);
    try {
      onSaved(await keep(await savePracticeGoal({ weekly_arrows: next })));
    } catch (e) {
      setError(toErrorDetails(e));
    }
    setSaving(false);
  }

  return (
    <form
      className="GoalForm panel stack"
      onSubmit={(e) => {
        e.preventDefault();
        if (value !== null) save(value);
      }}
    >
      <IntegerField
        label={T.goal.weekly}
        value={text}
        onChange={setText}
        min={1}
        max={MAX_WEEKLY_ARROWS}
        allowEmpty
        hint={value === null ? undefined : T.goal.monthlyHint(monthlyArrows(value, new Date()))}
      />
      <span className="hint muted small">{T.goal.changeHint}</span>
      {error && <ApiErrorAlert error={error} />}
      <button
        type="submit"
        className="primary block"
        disabled={saving || value === null || value === weeklyArrows}
      >
        {T.goal.save}
      </button>
      {weeklyArrows !== null && (
        <button
          type="button"
          className="GoalStop block"
          disabled={saving}
          onClick={() => save(null)}
        >
          {T.goal.stop}
        </button>
      )}
    </form>
  );
}

/** 達成の記録と、直近の週ごとの本数 */
function GoalHistory({ goal }: { goal: PracticeGoalRead }) {
  const T = useT();
  const hasGoal = goal.recent_weeks.some((week) => week.goal !== null);
  return (
    <section className="GoalHistory panel stack">
      <h2>{T.goal.history}</h2>
      {goal.achieved_weeks > 0 && (
        <div className="goal-records">
          <div>
            <span className="muted small">{T.goal.bestStreak}</span>
            <span className="GoalBestStreak value">{T.goal.weeks(goal.best_streak_weeks)}</span>
          </div>
          <div>
            <span className="muted small">{T.goal.achievedWeeks}</span>
            <span className="GoalAchievedWeeks value">{T.goal.weeks(goal.achieved_weeks)}</span>
          </div>
        </div>
      )}
      <WeeklyArrowsChart weeks={goal.recent_weeks} />
      {hasGoal && <span className="chart-goal-key muted small">{T.goal.chart.goalKey}</span>}
      <details className="GoalTable">
        <summary className="small">{T.goal.table.show}</summary>
        <table className="list">
          <thead>
            <tr>
              <th>{T.goal.table.week}</th>
              <th>{T.goal.table.arrows}</th>
              <th>{T.goal.table.goal}</th>
            </tr>
          </thead>
          <tbody>
            {[...goal.recent_weeks].reverse().map((week) => (
              <tr key={week.start}>
                <td>{T.goal.table.from(T.goal.date(week.start))}</td>
                <td>{week.arrows}</td>
                <td>
                  {week.goal ?? T.none}
                  {week.achieved && <span className="goal-achieved"> {T.goal.table.achieved}</span>}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </details>
    </section>
  );
}

import { useEffect, useState } from "react";
import { useCachedAppUser } from "@/hooks/useCachedAppUser";
import { useLoad } from "@/hooks/useLoad";
import { getPracticeGoal, type PracticeGoalRead } from "@/lib/api";
import { loadPracticeGoalCache, savePracticeGoalCache } from "@/lib/storage";
import { toDateOnly } from "@/lib/toDateOnly";

/**
 * ホームに出す練習の目標。控えがあるとき(目標を決めた人)だけ、控えをすぐ出して裏で API から読み直す。
 * ホームは開いただけでは API を叩かないようにしてあるので、目標の無い人には何も読まない
 */
export function usePracticeGoal(): PracticeGoalRead | null {
  const sub = useCachedAppUser()?.sub ?? null;
  const [goal, setGoal] = useState<PracticeGoalRead | null>(null);

  useEffect(() => {
    const cached = sub === null ? null : loadPracticeGoalCache(sub);
    // 週が明けていれば、控えの本数は先週のもの。読み直すまで出さない
    setGoal(cached !== null && cached.week.end >= toDateOnly(new Date()) ? cached : null);
  }, [sub]);

  const { data } = useLoad(
    () =>
      sub !== null && loadPracticeGoalCache(sub) !== null
        ? getPracticeGoal()
        : Promise.resolve(null),
    [sub],
  );
  useEffect(() => {
    if (sub === null || data === null) return;
    savePracticeGoalCache(sub, data);
    setGoal(data.weekly_arrows === null ? null : data);
  }, [sub, data]);

  return goal;
}

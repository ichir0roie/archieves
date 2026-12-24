import Link from "next/link";
import PracticeGoalProgress from "@/components/PracticeGoalProgress";
import type { PracticeGoalRead } from "@/lib/api";
import { GOAL_PATH } from "@/lib/destinations";
import { useT } from "@/lib/text";

/** ホームに出す、今週の目標と本数。押すと目標の画面へ行く */
export default function PracticeGoalCard({ goal }: { goal: PracticeGoalRead }) {
  const T = useT();
  return (
    <Link
      href={GOAL_PATH}
      className="PracticeGoalCard panel stack tight"
      aria-label={T.goal.cardLabel}
    >
      <PracticeGoalProgress goal={goal} />
    </Link>
  );
}

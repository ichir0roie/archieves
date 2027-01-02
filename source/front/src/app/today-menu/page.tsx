"use client";

import ApiErrorAlert from "@/components/ApiErrorAlert";
import BackButton from "@/components/BackButton";
import PageHeader from "@/components/PageHeader";
import PastMenus from "@/components/PastMenus";
import TodayMenuPanel from "@/components/TodayMenuPanel";
import { useTodayMenu } from "@/hooks/useTodayMenu";
import { useT } from "@/lib/text";

/** 今日のメニュー。直近の練習と日記から AI が書いた、今日の目標と気をつけること。下に前の日までの分を並べる */
export default function Page() {
  const T = useT();
  const { state, writing, requesting, error, ask } = useTodayMenu();

  return (
    <div className="page">
      <PageHeader title={T.todayMenu.title} />
      {error && <ApiErrorAlert error={error} />}
      {!state && !error && <p className="status empty">{T.loading}</p>}
      {state && (
        <TodayMenuPanel
          state={state}
          writing={writing}
          requesting={requesting}
          onAsk={ask}
        />
      )}
      {state && <PastMenus today={state.menu_date} />}
      <BackButton />
    </div>
  );
}

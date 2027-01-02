"use client";

import ApiErrorAlert from "@/components/ApiErrorAlert";
import TodayMenuPanel from "@/components/TodayMenuPanel";
import { useTodayMenu } from "@/hooks/useTodayMenu";
import { useT } from "@/lib/text";

/** ホームの「今日のメニュー」。押すとその場で AI に書かせ、進み具合と書けたものをホームに出す */
export default function HomeTodayMenu() {
  const T = useT();
  const { state, writing, requesting, error, ask, start } = useTodayMenu({ onDemand: true });

  return (
    <>
      {error && <ApiErrorAlert error={error} />}
      {state ? (
        <TodayMenuPanel
          state={state}
          writing={writing}
          requesting={requesting}
          onAsk={ask}
          withTitle
        />
      ) : (
        <button
          type="button"
          className="TodayMenuStart panel"
          disabled={requesting}
          aria-busy={requesting}
          onClick={start}
        >
          <span className="title">{T.todayMenu.title}</span>
          {requesting ? (
            <span
              className="spinner"
              aria-hidden="true"
            />
          ) : (
            <span className="muted small">{T.todayMenu.lead}</span>
          )}
        </button>
      )}
    </>
  );
}

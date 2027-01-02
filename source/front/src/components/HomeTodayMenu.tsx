"use client";

import { useState } from "react";
import Link from "next/link";
import ApiErrorAlert from "@/components/ApiErrorAlert";
import TodayMenuPanel from "@/components/TodayMenuPanel";
import { useTodayMenu } from "@/hooks/useTodayMenu";
import { TODAY_MENU } from "@/lib/destinations";
import { useT } from "@/lib/text";

/**
 * ホームの「今日のメニュー」。今日の分があればそのまま出し、無ければ、押すとその場で AI に書かせるボタンを出す。
 * すぐには書かせられないとき(同意がまだ・月額が上がるなど)は、押したあとに案内を出す
 */
export default function HomeTodayMenu() {
  const T = useT();
  const { state, writing, loading, requesting, error, ask, start } = useTodayMenu({ quiet: true });
  // 押した日。日付が変わったら、押す前に戻す
  const [pressedDate, setPressedDate] = useState<string | null>(null);
  const showsPanel =
    state !== null &&
    (state.menu !== null ||
      writing ||
      state.status === "failed" ||
      state.menu_date === pressedDate);
  // 今日の分があるか分かるまでは、押せるようにしない
  const busy = requesting || (loading && state === null);

  async function press() {
    const next = await start();
    setPressedDate(next?.menu_date ?? null);
  }

  return (
    <>
      {error && <ApiErrorAlert error={error} />}
      {showsPanel ? (
        <>
          <TodayMenuPanel
            state={state}
            writing={writing}
            requesting={requesting}
            onAsk={ask}
            withTitle
          />
          {state.menu && (
            <Link
              href={TODAY_MENU.href}
              className="TodayMenuMore small"
            >
              {T.todayMenu.openPast}
            </Link>
          )}
        </>
      ) : (
        <button
          type="button"
          className="TodayMenuStart panel"
          disabled={busy}
          aria-busy={busy}
          onClick={press}
        >
          <span className="title">{T.todayMenu.title}</span>
          {busy ? (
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

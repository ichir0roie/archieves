"use client";

import Link from "next/link";
import AiFundingNote from "@/components/AiFundingNote";
import ApiErrorAlert from "@/components/ApiErrorAlert";
import BackButton from "@/components/BackButton";
import PageHeader from "@/components/PageHeader";
import { useTodayMenu } from "@/hooks/useTodayMenu";
import { formatDateTime } from "@/lib/formatDateTime";
import { useT } from "@/lib/text";

/**
 * 今日のメニュー。直近の練習と日記から AI が書いた、今日の目標と気をつけること。
 * AI の利用に同意した人は、ボタンで API に書かせる。同意がまだなら、
 * 設定の画面へ案内する。画面から頼めない人には、本人の AI がトークン(MCP)で書く頼み方も出す
 */
export default function Page() {
  const T = useT();
  const { state, writing, requesting, error, ask } = useTodayMenu();
  const menu = state?.menu ?? null;
  const canRequest = state?.can_request ?? false;
  const needsConsent = state?.needs_consent ?? false;
  // 本人の AI が書いたあとは、前の失敗を知らせても直すことが無い
  const failed = state?.status === "failed" && (menu === null || canRequest);
  // API の日付(YYYY-MM-DD)は UTC の 0 時と読まれるので、UTC のまま書式にする
  const date =
    state &&
    new Intl.DateTimeFormat(T.intlLocale, {
      month: "long",
      day: "numeric",
      weekday: "short",
      timeZone: "UTC",
    }).format(new Date(state.menu_date));

  return (
    <div className="page">
      <PageHeader title={T.todayMenu.title} />
      {error && <ApiErrorAlert error={error} />}
      {!state && !error && <p className="status empty">{T.loading}</p>}
      {state && (
        <section className="TodayMenu panel stack">
          <h2>{date}</h2>
          {menu && (
            <>
              <p className="TodayMenuText pre-wrap">{menu.body}</p>
              <span className="muted small">
                {T.todayMenu.author(menu.author, formatDateTime(menu.updated_at))}
              </span>
            </>
          )}
          {writing && (
            <p
              className="muted small"
              role="status"
            >
              {menu ? T.todayMenu.rewriting : T.todayMenu.writing}
            </p>
          )}
          {failed && <p className="muted small">{T.todayMenu.failed}</p>}
          {!menu && !writing && !failed && <p>{T.todayMenu.empty}</p>}
          {needsConsent && (
            <div className="TodayMenuConsent stack tight">
              <p>{T.todayMenu.needsConsent}</p>
              <AiFundingNote state={state} />
              <Link href="/settings#ai">{T.todayMenu.openConsent}</Link>
            </div>
          )}
          {!menu && !writing && state.limit_reached && <AiFundingNote state={state} />}
          {!menu && !writing && !canRequest && (
            <div className="TodayMenuHowTo stack tight">
              <p className="muted small">{T.todayMenu.howTo}</p>
              <Link href="/settings">{T.todayMenu.openSettings}</Link>
            </div>
          )}
          {canRequest && (
            <button
              type="button"
              disabled={requesting}
              onClick={ask}
            >
              {menu ? T.todayMenu.rewrite : T.todayMenu.write}
            </button>
          )}
          {canRequest && <AiFundingNote state={state} />}
        </section>
      )}
      <BackButton />
    </div>
  );
}

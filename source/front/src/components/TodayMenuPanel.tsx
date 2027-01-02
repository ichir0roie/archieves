"use client";

import Link from "next/link";
import AiFundingNote from "@/components/AiFundingNote";
import TodayMenuBody from "@/components/TodayMenuBody";
import type { TodayMenuStateRead } from "@/lib/api";
import { formatDateTime } from "@/lib/formatDateTime";
import { useT } from "@/lib/text";

type Props = {
  state: TodayMenuStateRead;
  writing: boolean;
  requesting: boolean;
  onAsk: () => void;
  /** 見出しに「今日のメニュー」も入れる(画面の見出しが別にあるホーム) */
  withTitle?: boolean;
};

/**
 * 今日のメニューの中身。今日のメニューの画面とホームで使う。
 * AI の利用に同意した人は、ボタンで API に書かせる。同意がまだなら、
 * 設定の画面へ案内する。画面から頼めない人には、本人の AI がトークン(MCP)で書く頼み方も出す
 */
export default function TodayMenuPanel({
  state,
  writing,
  requesting,
  onAsk,
  withTitle = false,
}: Props) {
  const T = useT();
  const menu = state.menu;
  const canRequest = state.can_request;
  const needsConsent = state.needs_consent;
  // 本人の AI が書いたあとは、前の失敗を知らせても直すことが無い
  const failed = state.status === "failed" && (menu === null || canRequest);
  // API の日付(YYYY-MM-DD)は UTC の 0 時と読まれるので、UTC のまま書式にする
  const date = new Intl.DateTimeFormat(T.intlLocale, {
    month: "long",
    day: "numeric",
    weekday: "short",
    timeZone: "UTC",
  }).format(new Date(state.menu_date));

  return (
    <section className="TodayMenu stack tight">
      <div className="menu-head">
        <h2>{withTitle ? `${T.todayMenu.title} ${date}` : date}</h2>
        {menu && (
          <span className="muted small">
            {T.todayMenu.author(menu.author, formatDateTime(menu.updated_at))}
          </span>
        )}
      </div>
      {menu && <TodayMenuBody body={menu.body} />}
      {writing && (
        <div
          className="menu-writing panel"
          role="status"
        >
          <span
            className="spinner"
            aria-hidden="true"
          />
          <p>{menu ? T.todayMenu.rewriting : T.todayMenu.writing}</p>
        </div>
      )}
      {failed && <p className="status error">{T.todayMenu.failed}</p>}
      {!menu && !writing && (
        <div className="panel stack">
          {!failed && (
            <div className="stack tight">
              <p className="menu-empty">{T.todayMenu.empty}</p>
              {(canRequest || needsConsent) && (
                <p className="muted small">{T.todayMenu.emptyLead}</p>
              )}
            </div>
          )}
          {canRequest && (
            <div className="stack tight">
              <button
                type="button"
                className="primary large block"
                disabled={requesting}
                onClick={onAsk}
              >
                {T.todayMenu.write}
              </button>
              <AiFundingNote state={state} />
            </div>
          )}
          {needsConsent && (
            <div className="TodayMenuConsent stack tight">
              <p className="small">{T.todayMenu.needsConsent}</p>
              <Link
                href="/settings#ai"
                className="link-button"
              >
                {T.todayMenu.openConsent}
              </Link>
              <AiFundingNote state={state} />
            </div>
          )}
          {state.limit_reached && <AiFundingNote state={state} />}
          {!canRequest && (
            <details
              className="TodayMenuHowTo"
              // ほかに書かせる方法があるときは、畳んでおく
              open={!needsConsent && !state.limit_reached}
            >
              <summary className="small">{T.todayMenu.howToTitle}</summary>
              <div className="stack tight">
                <p className="muted small">{T.todayMenu.howTo}</p>
                <Link href="/settings">{T.todayMenu.openSettings}</Link>
              </div>
            </details>
          )}
        </div>
      )}
      {menu && canRequest && (
        <div className="menu-rewrite">
          <button
            type="button"
            disabled={requesting}
            onClick={onAsk}
          >
            {T.todayMenu.rewrite}
          </button>
          <AiFundingNote state={state} />
        </div>
      )}
    </section>
  );
}

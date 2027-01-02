"use client";

import { useEffect, useState } from "react";
import ApiErrorAlert from "@/components/ApiErrorAlert";
import TodayMenuBody from "@/components/TodayMenuBody";
import { useLoad } from "@/hooks/useLoad";
import { listPastMenus, type TodayMenuRead } from "@/lib/api";
import { useT } from "@/lib/text";
import { formatMenuDate, menuSummary } from "@/lib/todayMenu";

const PAGE_SIZE = 30;

/** 前の日までのメニュー。日付と目標だけを並べ、押すと本文を開く。today(その日は含まない)より前を新しい順に出す */
export default function PastMenus({ today }: { today: string }) {
  const T = useT();
  const [menus, setMenus] = useState<Array<TodayMenuRead>>([]);
  // ここに出したものより前を読む。「もっと見る」で、最後の日付に進める
  const [before, setBefore] = useState(today);
  const { data, loading, error } = useLoad(async () => {
    const page = await listPastMenus({ before, limit: PAGE_SIZE });
    return { before, page };
  }, [before]);

  useEffect(() => {
    // 開いたまま日付が変わったら、最初から読み直す
    setBefore(today);
  }, [today]);

  useEffect(() => {
    if (data === null) return;
    setMenus((prev) => [...prev.filter((menu) => menu.menu_date >= data.before), ...data.page]);
  }, [data]);

  const last = menus.at(-1);
  const hasMore = data !== null && data.page.length === PAGE_SIZE;

  if (error) return <ApiErrorAlert error={error} />;
  if (last === undefined) return null;
  return (
    <section className="PastMenus stack tight">
      <h2>{T.todayMenu.pastTitle}</h2>
      {menus.map((menu) => (
        <details
          key={menu.menu_date}
          className="PastMenu"
        >
          <summary>
            <span className="past-menu-date">{formatMenuDate(menu.menu_date, T.intlLocale)}</span>
            <span className="past-menu-summary">{menuSummary(menu.body)}</span>
          </summary>
          <TodayMenuBody body={menu.body} />
        </details>
      ))}
      {hasMore && (
        <button
          type="button"
          disabled={loading}
          onClick={() => setBefore(last.menu_date)}
        >
          {T.todayMenu.morePast}
        </button>
      )}
    </section>
  );
}

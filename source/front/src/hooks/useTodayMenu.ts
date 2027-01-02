import { useEffect, useState } from "react";
import { useCachedAppUser } from "@/hooks/useCachedAppUser";
import { useLoad } from "@/hooks/useLoad";
import { useOnResume } from "@/hooks/useOnResume";
import {
  getTodayMenu,
  pollTodayMenu,
  requestTodayMenu,
  toErrorDetails,
  type ErrorDetails,
  type TodayMenuStateRead,
} from "@/lib/api";
import { loadTodayMenuCache, saveTodayMenuCache } from "@/lib/storage";
import { todayInJapan } from "@/lib/todayMenu";

const POLL_INTERVAL_MS = 5_000;

/**
 * 今日のメニュー。書かせるのはボタン(ask・start)だけで、開いただけでは頼まない。
 * 書いている間は読み直しを続ける。画面に戻ったときも読み直す(日付が変わっていることがある)
 *
 * onDemand(ホーム)では、開いただけで API を叩かない。押す(start)まで state は null のまま。
 * この端末で今日の分を書かせた・見たあとは、控えから出して読み直す
 */
export function useTodayMenu({ onDemand = false }: { onDemand?: boolean } = {}) {
  const sub = useCachedAppUser()?.sub ?? null;
  const [state, setState] = useState<TodayMenuStateRead | null>(null);
  const [reloadKey, setReloadKey] = useState(0);
  const loaded = useLoad(
    () => (onDemand && state === null ? Promise.resolve(null) : getTodayMenu()),
    [reloadKey],
  );
  const [requestError, setRequestError] = useState<ErrorDetails | null>(null);
  const [requesting, setRequesting] = useState(false);
  const writing = state?.status === "pending" || state?.status === "running";
  // 書いている間だけ、読むたびに上げて次の回を予約する
  const [round, setRound] = useState(0);

  useEffect(() => {
    const next = loaded.data;
    if (next === null) return;
    // ホームでは、日付が変わったら押す前に戻す
    setState((prev) =>
      onDemand && prev !== null && prev.menu_date !== next.menu_date ? null : next,
    );
  }, [loaded.data, onDemand]);

  useEffect(() => {
    if (!onDemand || sub === null) return;
    const cached = loadTodayMenuCache(sub);
    if (cached === null || cached.menu_date !== todayInJapan()) return;
    setState((prev) => prev ?? cached);
    setReloadKey((key) => key + 1);
  }, [onDemand, sub]);

  useEffect(() => {
    if (sub !== null && state !== null) saveTodayMenuCache(sub, state);
  }, [sub, state]);

  useOnResume(() => setReloadKey((key) => key + 1));

  useEffect(() => {
    if (!writing) return;
    let cancelled = false;
    const timer = window.setTimeout(async () => {
      // 裏に回っている間は読まない。戻ったときに読み直す
      const next = document.visibilityState === "visible" ? await pollTodayMenu() : null;
      if (cancelled) return;
      if (next !== null) setState(next);
      setRound((current) => current + 1);
    }, POLL_INTERVAL_MS);
    return () => {
      cancelled = true;
      window.clearTimeout(timer);
    };
  }, [writing, round]);

  async function run(action: () => Promise<TodayMenuStateRead>) {
    setRequesting(true);
    setRequestError(null);
    try {
      setState(await action());
    } catch (e) {
      setRequestError(toErrorDetails(e));
    }
    setRequesting(false);
  }

  const ask = () => run(requestTodayMenu);

  /** まだ読んでいない所から、一押しで書かせる。もう書いてあれば、書き直させずに出す */
  const start = () =>
    run(async () => {
      const current = await getTodayMenu();
      // 月額が上がる人には、頼む前に額を見せる(ボタンは TodayMenuPanel が出す)
      const asksNow =
        current.menu === null && current.can_request && current.raises_to_usd === null;
      return asksNow ? requestTodayMenu() : current;
    });

  return {
    state,
    writing,
    requesting,
    error: requestError ?? loaded.error,
    ask,
    start,
  };
}

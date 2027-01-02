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
 * 書いている間は読み直しを続ける。画面に戻ったときも読み直す(日付が変わっていることがある)。
 * この端末で見た今日の分は控えておき、読み終わる前や圏外でも出す
 *
 * quiet(ホーム)では、開いたときに読めなくてもエラーにしない(state が null のまま loading が終わる)
 */
export function useTodayMenu({ quiet = false }: { quiet?: boolean } = {}) {
  const sub = useCachedAppUser()?.sub ?? null;
  const [state, setState] = useState<TodayMenuStateRead | null>(null);
  const [reloadKey, setReloadKey] = useState(0);
  const loaded = useLoad(() => (quiet ? pollTodayMenu() : getTodayMenu()), [reloadKey]);
  const [requestError, setRequestError] = useState<ErrorDetails | null>(null);
  const [requesting, setRequesting] = useState(false);
  const writing = state?.status === "pending" || state?.status === "running";
  // 書いている間だけ、読むたびに上げて次の回を予約する
  const [round, setRound] = useState(0);

  useEffect(() => {
    if (loaded.data !== null) setState(loaded.data);
  }, [loaded.data]);

  useEffect(() => {
    if (sub === null) return;
    const cached = loadTodayMenuCache(sub);
    if (cached === null || cached.menu_date !== todayInJapan()) return;
    setState((prev) => prev ?? cached);
  }, [sub]);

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
    let next: TodayMenuStateRead | null = null;
    try {
      next = await action();
      setState(next);
    } catch (e) {
      setRequestError(toErrorDetails(e));
    }
    setRequesting(false);
    return next;
  }

  const ask = () => run(requestTodayMenu);

  /** 一押しで書かせる。開いたままの間に状態が変わっていることがあるので、読み直してから頼む */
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
    loading: loaded.loading,
    requesting,
    error: requestError ?? loaded.error,
    ask,
    start,
  };
}

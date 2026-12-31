import { useEffect, useState } from "react";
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

const POLL_INTERVAL_MS = 5_000;

/** 今日のメニューを読む。まだ頼んでいなければ、開いたときにそのまま頼む(頼めない人には何もしない) */
async function openTodayMenu(): Promise<TodayMenuStateRead> {
  const state = await getTodayMenu();
  // 一度失敗したものは、開くたびに頼み直さず、ボタンに任せる
  const isFirst = state.menu === null && state.status === null;
  return isFirst && state.can_request ? requestTodayMenu() : state;
}

/** 今日のメニュー。書いている間は読み直しを続ける。画面に戻ったときも読み直す(日付が変わっていることがある) */
export function useTodayMenu() {
  const [reloadKey, setReloadKey] = useState(0);
  const loaded = useLoad(openTodayMenu, [reloadKey]);
  const [state, setState] = useState<TodayMenuStateRead | null>(null);
  const [requestError, setRequestError] = useState<ErrorDetails | null>(null);
  const [requesting, setRequesting] = useState(false);
  const writing = state?.status === "pending" || state?.status === "running";
  // 書いている間だけ、読むたびに上げて次の回を予約する
  const [round, setRound] = useState(0);

  useEffect(() => {
    if (loaded.data !== null) setState(loaded.data);
  }, [loaded.data]);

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

  async function ask() {
    setRequesting(true);
    setRequestError(null);
    try {
      setState(await requestTodayMenu());
    } catch (e) {
      setRequestError(toErrorDetails(e));
    }
    setRequesting(false);
  }

  return {
    state,
    writing,
    requesting,
    error: requestError ?? loaded.error,
    ask,
  };
}

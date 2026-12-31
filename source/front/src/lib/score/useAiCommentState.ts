import { useEffect, useRef, useState } from "react";
import { getAiCommentState, type AiCommentStateRead } from "@/lib/api";

const POLL_INTERVAL_MS = 5_000;

export function isWritingAiComment(state: AiCommentStateRead | null): boolean {
  return state?.status === "pending" || state?.status === "running";
}

/**
 * 画面から頼んだ AI コメントの進み具合。書いている間は読み直しを続け、書き終わったら onWritten を呼ぶ。
 * 読めなくても画面は使えるので、エラーは出さずに次の回に任せる。
 * reloadKey を変えると、すぐに読み直す(画面に戻ったとき)。
 */
export function useAiCommentState(gameId: number | null, reloadKey: number, onWritten: () => void) {
  const [state, setState] = useState<AiCommentStateRead | null>(null);
  const written = useRef(onWritten);
  written.current = onWritten;
  const writing = isWritingAiComment(state);
  // 書いている間だけ、読むたびに上げて次の回を予約する
  const [round, setRound] = useState(0);

  useEffect(() => {
    if (gameId === null) return;
    let cancelled = false;
    void getAiCommentState(gameId).then((next) => {
      if (cancelled) return;
      if (next !== null) setState(next);
      if (writing && next?.status === "done") written.current();
      setRound((current) => current + 1);
    });
    return () => {
      cancelled = true;
    };
    // writing は読んだ時の値でよい。入れると、書き始め・書き終わりのたびにもう一度読む
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [gameId, reloadKey]);

  useEffect(() => {
    if (gameId === null || !writing) return;
    let cancelled = false;
    const timer = window.setTimeout(async () => {
      // 裏に回っている間は読まない。戻ったときは reloadKey で読み直す
      const next = document.visibilityState === "visible" ? await getAiCommentState(gameId) : null;
      if (cancelled) return;
      if (next !== null) setState(next);
      if (next?.status === "done") written.current();
      setRound((current) => current + 1);
    }, POLL_INTERVAL_MS);
    return () => {
      cancelled = true;
      window.clearTimeout(timer);
    };
  }, [gameId, writing, round]);

  return [state, setState] as const;
}

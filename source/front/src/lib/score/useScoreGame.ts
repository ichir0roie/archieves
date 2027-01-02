"use client";

import { useEffect, useRef, useState } from "react";
import { useRouter } from "next/navigation";
import {
  ScoreManager,
  SheetConflictError,
  type ScoreProgress,
  type SheetConflictKind,
} from "@/lib/score/scoreManager";
import { type SheetPoint } from "@/lib/score/scoreSheetCache";
import { toErrorDetails, type ErrorDetails } from "@/lib/api";
import { getCurrentUser } from "@/lib/auth/currentUser";
import { type CommentTarget } from "@/lib/comment";
import { type RoundSetup } from "@/lib/score/scoreConfig";
import { matchPath } from "@/lib/score/match";
import { usePhotoQueue } from "@/lib/photo/usePhotoQueue";
import { listQueuedPhotos } from "@/lib/photo/photoStore";
import { analyzeQueuedPhoto } from "@/lib/photo/queuedAnalysis";

/** The notes shown on the entry screen: the game's, and the round/end in progress. */
export interface ScoreComments {
  game: string | null;
  round: string | null;
  end: string | null;
}

/**
 * ほかの画面・端末で変わった・消えたゲームを、どうするか。overwrite は手元の記録で上書き、saveAsNew は
 * 別のゲームとして保存、reload は手元を捨てて読み直す、discard は手元を捨てて閉じる
 */
export type ConflictChoice = "overwrite" | "saveAsNew" | "reload" | "discard";

/**
 * 端末の写真の推測を、まだ推測を入れていないエンドに入れる。処理の途中の写真は、処理し終えるまで待つ。
 * 推測は今開いているエンドにしか入らないので、処理の途中に ▶▶ や終了を押したエンドを、終了の保存の
 * 前にここで埋める(保存したゲームを開き直すと、保存したエンドには推測を入れ直さない。scoreManager.ts の
 * fromSheetRead)
 */
async function applyPendingEstimates(scoreManager: ScoreManager, sub: string) {
  for (const photo of await listQueuedPhotos(sub, scoreManager.photoQueueKey)) {
    if (photo.unreadable || !scoreManager.needsEstimatesAt(photo.roundIndex, photo.endIndex)) continue;
    // 処理できなかった写真は飛ばす(矢 0 本のまま保存し、補正の画面の「推測を入れる」で入る)
    const analyzed = await analyzeQueuedPhoto(photo).catch(() => null);
    const estimates = analyzed?.analysis?.estimates;
    if (estimates) scoreManager.applyEstimatesAt(photo.roundIndex, photo.endIndex, estimates);
  }
}

/**
 * 点数の入力の画面の、ゲーム・ラウンド・エンド・矢の流れ。記録は手元のキャッシュにだけ書き
 * (ScoreManager)、API には保存・終了のときに一度に送る。キャッシュが無ければ(ゲームを始めずに
 * 開いた)ホームへ戻す。
 *
 * beforeLeave は、終了の保存が済んで画面を離れる直前に呼ぶ(離れるときの確認を外す)。
 */
export function useScoreGame(beforeLeave: () => void) {
  const router = useRouter();
  const [manager, setManager] = useState<ScoreManager | null>(null);
  // 写真を端末に置くときの持ち主(ログインの sub)
  const [sub, setSub] = useState<string | null>(null);
  const [mirrorPoints, setMirrorPoints] = useState<Array<SheetPoint>>([]);
  const [progress, setProgress] = useState<ScoreProgress | null>(null);
  const [comments, setComments] = useState<ScoreComments>({
    game: null,
    round: null,
    end: null,
  });
  const [hasUnsavedChanges, setHasUnsavedChanges] = useState(false);
  const [error, setError] = useState<ErrorDetails | null>(null);
  // 保存しようとしたら、ほかの画面・端末で変わって・消えていた。どうするかを尋ねる
  const [conflict, setConflict] = useState<SheetConflictKind | null>(null);
  const [isSaving, setIsSaving] = useState(false);
  // 終了の送信から画面を離れるまで覆いを出す。送れたあとも、スコアの画面に替わるまでは残す
  const [isFinishing, setIsFinishing] = useState(false);
  // isSaving は画面用。閉じ込められた古い値を見て二つ目の保存が通ることがあるので、
  // 重なりの防止はこちらで判定する
  const inFlight = useRef(false);

  // manager は可変で同じ参照のままなので、変えるたびに中身を React の状態へ写す
  function syncFrom(scoreManager: ScoreManager) {
    setMirrorPoints([...scoreManager.currentPoints]);
    setProgress(scoreManager.progress);
    setComments({
      game: scoreManager.gameComment,
      round: scoreManager.roundComment,
      end: scoreManager.endComment,
    });
    setHasUnsavedChanges(scoreManager.hasUnsavedChanges);
  }

  useEffect(() => {
    let cancelled = false;
    async function open() {
      const { userId } = await getCurrentUser();
      const scoreManager = await ScoreManager.resume(userId);
      if (cancelled) return;
      if (!scoreManager) {
        router.replace("/");
        return;
      }
      setSub(userId);
      setManager(scoreManager);
      syncFrom(scoreManager);
    }
    open().catch(() => {
      if (!cancelled) router.replace("/");
    });
    return () => {
      cancelled = true;
    };
    // 開いたときに一度だけキャッシュから読む
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // 終了の保存が済んだら待たずにスコアの画面へ替われるよう、先に読んでおく
  useEffect(() => {
    router.prefetch("/score-view");
  }, [router]);

  /** 手元だけで済む操作。保存の途中は記録を変えない(応答の id を同じ位置に当てるため) */
  function act(action: (scoreManager: ScoreManager) => void) {
    if (!manager || inFlight.current) return;
    action(manager);
    syncFrom(manager);
  }

  async function sendToApi(action: (scoreManager: ScoreManager) => Promise<void>): Promise<boolean> {
    if (!manager || inFlight.current) return false;
    inFlight.current = true;
    setIsSaving(true);
    try {
      await action(manager);
      setError(null);
      return true;
    } catch (e) {
      if (e instanceof SheetConflictError) {
        setError(null);
        setConflict(e.kind);
      } else {
        setError(toErrorDetails(e));
      }
      return false;
    } finally {
      syncFrom(manager);
      inFlight.current = false;
      setIsSaving(false);
    }
  }

  // 写真モード: 撮った写真は端末で処理し、終了したあとに送る
  const photos = usePhotoQueue(manager, sub, () => manager && syncFrom(manager));

  // 写真の推測を、今のエンドの矢として入れる(人が直す下書き)。矢の無いエンドに一度だけ入れる
  // (ScoreManager.applyEstimates)ので、推測し終えたとき・エンドを開いたときのどちらでもここで入れる。
  // 保存の途中に推測し終えたら、保存が済んで isSaving が戻ったときに入れる
  const estimates = photos.current?.result?.estimates;
  useEffect(() => {
    if (!manager || manager.photoPhase === null || !estimates || estimates.length === 0) return;
    if (inFlight.current) return;
    manager.applyEstimates(estimates);
    syncFrom(manager);
  }, [manager, estimates, progress?.roundNumber, progress?.endNumber, isSaving]);

  // 推測を入れた扱いで矢の無いエンド。読み込んだエンドは全部入れた扱い(scoreManager.ts の fromSheetRead)なので、
  // 前のバージョンで処理の途中に離れたエンドや、終了のときに処理できなかったエンドもこうなる。人が全部外した
  // エンドと見分けられないので、自動では入れず、押して入れてもらう
  const canFillEstimates =
    manager !== null &&
    manager.photoPhase !== null &&
    estimates !== undefined &&
    estimates.length > 0 &&
    mirrorPoints.length === 0 &&
    !manager.needsEstimatesAt(manager.position.roundIndex, manager.position.endIndex);

  /** 写真モード: 今のエンドに写真の推測を入れる(canFillEstimates のとき) */
  function fillEstimates() {
    if (!estimates) return;
    act((scoreManager) => {
      scoreManager.resetEstimates();
      scoreManager.applyEstimates(estimates);
    });
  }

  function next(point: number, x: number | null, y: number | null) {
    act((scoreManager) => scoreManager.addPoint(point, x, y));
  }

  function movePoint(index: number, point: number, x: number, y: number) {
    act((scoreManager) => scoreManager.movePoint(index, point, x, y));
  }

  /**
   * 写真モード: 今のエンドの写真の的を、手で合わせた 4 点で補正し直す。replace なら、このエンドの矢を
   * 外して、補正し直した推測を入れ直す。できたら true
   */
  async function alignPhoto(points: Array<[number, number]>, replace: boolean) {
    let estimates: Array<{ x: number; y: number }>;
    try {
      estimates = await photos.realign(points);
    } catch {
      return false;
    }
    if (replace) {
      act((scoreManager) => {
        scoreManager.resetEstimates();
        scoreManager.applyEstimates(estimates);
      });
    }
    return true;
  }

  function backPoint() {
    act((scoreManager) => scoreManager.removePoint());
  }

  /** 今のエンドの index 番目の矢を外す(写真モードで、推測が拾った矢でないものを外す) */
  function removePointAt(index: number) {
    act((scoreManager) => scoreManager.removePointAt(index));
  }

  function forwardPoint() {
    act((scoreManager) => scoreManager.restorePoint());
  }

  function backEnd() {
    act((scoreManager) => scoreManager.goBackEnd());
  }

  function forwardEnd() {
    act((scoreManager) => scoreManager.goForwardEnd());
  }

  // CommentBar のモーダルは書けたかを待つので、Promise で返す。手元に書くだけなので失敗しない
  async function saveComment(target: CommentTarget, body: string) {
    act((scoreManager) => scoreManager.saveComment(target, body));
  }

  function applySetup(setup: RoundSetup) {
    act((scoreManager) => scoreManager.applySetup(setup));
  }

  async function save() {
    await sendToApi((scoreManager) => scoreManager.save());
  }

  /**
   * 保存が失敗したら画面に残る(キャッシュも残るので、もう一度押せる)。prepare は保存の前に済ませること
   * (ほかの所で変わったゲームを、どう保存するか)
   */
  async function finish(prepare: (scoreManager: ScoreManager) => Promise<void> = async () => {}) {
    if (!manager || inFlight.current) return;
    setIsFinishing(true);
    const sent = await sendToApi(async (scoreManager) => {
      await prepare(scoreManager);
      // 端末の写真が読めなくても(IndexedDB の失敗)、記録の保存は止めない
      if (scoreManager.photoPhase !== null && sub !== null)
        await applyPendingEstimates(scoreManager, sub).catch(() => undefined);
      const gameId = await scoreManager.finish();
      // 写真モード: 保存したエンドの id を写真に付け、送り始める(送るのは画面を移ったあとも続く)
      if (scoreManager.photoPhase !== null) await photos.releaseForUpload(gameId !== null);
      beforeLeave();
      if (gameId === null) {
        router.replace("/");
        return;
      }
      // 試合のゲームは、ほかの人と比べられる試合の結果へ
      if (scoreManager.matchId !== null) {
        router.push(matchPath(scoreManager.matchId));
        return;
      }
      const params = new URLSearchParams();
      params.set("gameId", String(gameId));
      router.push(`/score-view?${params.toString()}`);
    });
    if (!sent) setIsFinishing(false);
  }

  async function resolveConflict(choice: ConflictChoice) {
    const kind = conflict;
    if (!manager || kind === null) return;
    setConflict(null);
    if (choice === "overwrite") {
      await finish((scoreManager) => scoreManager.rebaseOntoLatest());
      return;
    }
    if (choice === "saveAsNew") {
      await finish(async (scoreManager) => {
        const clientKey = crypto.randomUUID();
        scoreManager.detach(
          clientKey,
          await photos.moveUnreleased(clientKey),
          kind === "gone",
        );
      });
      return;
    }
    await sendToApi(async (scoreManager) => {
      if (choice === "reload") {
        await scoreManager.reloadLatest();
        await photos.discardUnreleased();
        return;
      }
      await photos.discardUnreleased();
      scoreManager.discard();
      beforeLeave();
      router.replace("/");
    });
  }

  return {
    manager,
    mirrorPoints,
    progress,
    comments,
    hasUnsavedChanges,
    saveComment,
    next,
    backPoint,
    removePointAt,
    forwardPoint,
    backEnd,
    forwardEnd,
    applySetup,
    save,
    finish: () => finish(),
    conflict,
    resolveConflict,
    closeConflict: () => setConflict(null),
    movePoint,
    alignPhoto,
    fillEstimates: canFillEstimates ? fillEstimates : null,
    photos,
    error,
    isSaving,
    isFinishing,
  };
}

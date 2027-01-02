"use client";

import { useEffect, useRef, useState } from "react";
import { listGamePhotos, photoFileUrl, type EndPhotoRead } from "@/lib/api";
import { useOnResume } from "@/hooks/useOnResume";
import type { ScoreManager } from "@/lib/score/scoreManager";
import {
  currentTargetTypeId,
  getTargetType,
  isCustomTargetType,
  resolveTargetType,
} from "@/lib/score/scoreConfig";
import type { Point } from "./alignment";
import { PHOTO_SENT_EVENT, PHOTOS_RELEASED_EVENT } from "./photoUploader";
import {
  PHOTO_MAX_BYTES,
  addQueuedPhoto,
  deleteQueuedPhoto,
  getPhotoFiles,
  listQueuedPhotos,
  toUploadable,
  updateQueuedPhoto,
  type AnalysisSettings,
  type QueuedPhoto,
} from "./photoStore";
import {
  analyzeQueuedPhoto,
  isAnalysisCurrent,
  realignQueuedPhoto,
  sameSettings,
  settingsOf,
} from "./queuedAnalysis";
import { alignmentPointsOf } from "./vision/target";
import { reanalyzeStoredPhoto } from "./storedPhoto";

/** 写真の処理の結果のうち、画面に要るもの。端末で処理したものと、API から読んだもののどちらでも同じ形 */
export interface PhotoResult {
  /** 画像が、的を正面から見た形に補正したもの */
  rectified: boolean;
  /** 補正した画像が、的に対する割合で -displayExtent から 1 + displayExtent までを写す */
  displayExtent: number | null;
  /** 推測した矢(確からしい順。x・y は的に対する割合) */
  estimates: Array<{ x: number; y: number; confidence: number }>;
}

/** 今のエンドの写真 */
export interface EndPhotoView {
  /** 出す画像。端末の写真なら補正した荒い画像、送り終えた写真なら置き場の表示の画像。処理を終えるまでは null */
  imageUrl: string | null;
  /** 処理の結果。処理を終えるまでは null */
  result: PhotoResult | null;
  /** 写真を読めなかった(撮り直してもらう) */
  unreadable: boolean;
  /** 前に手で合わせた 4 点 */
  alignment: Array<Point> | null;
}

/** 撮った写真を端末に置けなかったわけ。読み込めなかった・大きすぎた */
export type CaptureError = "convertFailed" | "tooLarge";

/** 的の種類の直径(cm)。読めない名前なら null(処理は 80cm とみなす) */
function targetDiameterCmOf(targetType: string): number | null {
  const id = currentTargetTypeId(targetType);
  if (getTargetType(id) === undefined && !isCustomTargetType(id)) return null;
  return resolveTargetType(id).sizeCm;
}

/**
 * ゲームの今の、写真の処理に使う設定。ゲームの中のラウンドは同じ的にする(ScoreManager.applySetup が
 * すべてのラウンドに当てる)ので、的の大きさは今のラウンドのものを、どのエンドの写真にも使う
 */
function analysisSettings(manager: ScoreManager): AnalysisSettings {
  const { nockColor, fletchColor, targetType } = manager.gameSetup;
  return {
    nockColor,
    fletchColor,
    targetDiameterCm: targetDiameterCmOf(targetType),
  };
}

/**
 * 写真モードの記入画面の写真。
 *
 * 撮ったら端末(photoStore.ts)に置き、端末で処理する(推測した矢は、useScoreGame が今のエンドに入れる)。
 * 処理の途中で画面を閉じたら、次に開いたときに続きを処理する。送るのはゲームを終了したあと
 * (releaseForUpload で送り係に渡す)。送り終えた写真は置き場から読む。
 * ノックの色や的を設定で変えたら、端末の写真を新しい設定で処理し直す。推測を入れるのは矢の無いエンドに
 * 一度だけ(ScoreManager.applyEstimates)なので、人が直したエンドの矢は変わらない
 */
export function usePhotoQueue(manager: ScoreManager | null, sub: string | null, onManagerChange: () => void) {
  const [queued, setQueued] = useState<QueuedPhoto[]>([]);
  const [serverPhotos, setServerPhotos] = useState<Record<number, EndPhotoRead>>({});
  const [captureError, setCaptureError] = useState<CaptureError | null>(null);
  // 処理し直しが一時的な失敗(Worker の時間切れなど)で投げた写真。次の処理し直しが済むまで、処理中の形で出さない
  const [failedIds, setFailedIds] = useState<ReadonlySet<string>>(new Set());
  // 荒い画像の URL。写真ごとに一つ作り、読み直しても作り直さない
  const previewUrls = useRef(new Map<string, { size: number; url: string }>());
  // 的を合わせるときに開いた元の写真の URL。次に開くときに返す
  const originalUrl = useRef<string | null>(null);
  const analyzing = useRef(false);
  // 処理している間に、処理し直す写真が増えた(設定を変えた・撮った)
  const analyzeAgain = useRef(false);
  // reloadQueued の読み直しの番号。後から始めた読み直しの結果を、先に始めた読み直しの結果で上書きしない
  const reloadSeq = useRef(0);
  const appliedSeq = useRef(0);
  // 撮り直している途中のエンドと、撮った写真の id。そのエンドのほかの写真(消す写真)は、読み直しても処理中の形で出す
  const retaking = useRef<{ roundIndex: number; endIndex: number; id: string } | null>(null);
  const latest = useRef({ manager, sub });
  latest.current = { manager, sub };

  const enabled = manager !== null && manager.photoPhase !== null && sub !== null;
  const settings = manager ? analysisSettings(manager) : null;
  const settingsKey = JSON.stringify(settings);

  /**
   * 撮り直して消す写真なら、処理中の形にする(結果を出すとその推測が入り、的も押せる)。
   * state から外すと、置き場の写真の結果が出てしまう
   */
  function hideRetaken(photo: QueuedPhoto): QueuedPhoto {
    const r = retaking.current;
    if (!r || photo.roundIndex !== r.roundIndex || photo.endIndex !== r.endIndex || photo.id === r.id) return photo;
    return {
      ...photo,
      analysis: null,
      preview: null,
      unreadable: false,
    };
  }

  async function reloadQueued(): Promise<QueuedPhoto[]> {
    const { manager: m, sub: s } = latest.current;
    if (!m || !s) return [];
    const seq = ++reloadSeq.current;
    const photos = await listQueuedPhotos(s, m.photoQueueKey);
    if (seq > appliedSeq.current) {
      appliedSeq.current = seq;
      setQueued(photos.map(hideRetaken));
    }
    return photos;
  }

  async function reloadServerPhotos() {
    const m = latest.current.manager;
    if (!m || m.gameId === null) return;
    try {
      const photos = await listGamePhotos(m.gameId);
      setServerPhotos(Object.fromEntries(photos.map((photo) => [photo.end_id, photo])));
    } catch {
      // 読めなければ前のまま。次に開いたときに読み直す
    }
  }

  /**
   * 処理を終えていない写真と、今と違う設定・バージョンで処理した写真を処理する。今のエンドの写真を先に、
   * ほかは撮った順に。処理できなかった写真は、次に開いたときに処理し直す
   */
  async function analyzePending() {
    if (analyzing.current) {
      analyzeAgain.current = true;
      return;
    }
    analyzing.current = true;
    try {
      do {
        analyzeAgain.current = false;
        const tried = new Set<string>();
        for (;;) {
          // 処理している間に撮った写真も続けて処理する
          const pending = (await reloadQueued()).filter(
            (photo) => !photo.unreadable && !isAnalysisCurrent(photo) && !tried.has(photo.id),
          );
          const position = latest.current.manager?.position;
          const next =
            pending.find(
              (photo) => photo.roundIndex === position?.roundIndex && photo.endIndex === position?.endIndex,
            ) ?? pending[0];
          if (!next) break;
          tried.add(next.id);
          const failed = await analyzeQueuedPhoto(next).then(
            () => false,
            () => true,
          );
          setFailedIds((current) => {
            if (current.has(next.id) === failed) return current;
            const updated = new Set(current);
            if (failed) updated.add(next.id);
            else updated.delete(next.id);
            return updated;
          });
        }
      } while (analyzeAgain.current);
    } finally {
      analyzing.current = false;
    }
  }

  /** 端末の写真に持たせた処理の設定を、ゲームの今の設定にする。変わった写真は analyzePending が処理し直す */
  async function syncSettings() {
    const { manager: m, sub: s } = latest.current;
    if (!m || !s) return;
    const next = analysisSettings(m);
    for (const photo of await listQueuedPhotos(s, m.photoQueueKey)) {
      if (sameSettings(settingsOf(photo), next)) continue;
      await updateQueuedPhoto(photo.id, (current) => ({ ...current, ...next }));
    }
  }

  /** 今のエンドの写真を撮った。撮り直しなら、前の写真とその推測で入れた矢を捨てる */
  async function capture(file: File) {
    const { manager: m, sub: s } = latest.current;
    if (!m || !s) return;
    const uploadable = await toUploadable(file);
    if (!uploadable || uploadable.blob.size > PHOTO_MAX_BYTES) {
      setCaptureError(uploadable ? "tooLarge" : "convertFailed");
      return;
    }
    setCaptureError(null);
    const { roundIndex, endIndex } = m.position;
    const id = crypto.randomUUID();
    if (m.currentEndHasPhoto) m.resetEstimates();
    // 撮った写真を読み直すまでは、前に始まった読み直し(消す前の写真を読んでいる)の結果でも、
    // 消す写真を処理中の形で出す
    retaking.current = {
      roundIndex,
      endIndex,
      id,
    };
    try {
      setQueued((current) => current.map(hideRetaken));
      for (const photo of await listQueuedPhotos(s, m.photoQueueKey)) {
        if (photo.roundIndex === roundIndex && photo.endIndex === endIndex) await deleteQueuedPhoto(photo.id);
      }
      await addQueuedPhoto(
        {
          id,
          sub: s,
          gameKey: m.photoQueueKey,
          roundIndex,
          endIndex,
          endId: null,
          contentType: uploadable.contentType,
          takenAt: new Date().toISOString(),
          ...analysisSettings(m),
          analysis: null,
          analyzedWith: null,
          preview: null,
          unreadable: false,
          endMissing: false,
        },
        uploadable.blob,
      );
      m.markPhoto();
      await reloadQueued();
    } finally {
      retaking.current = null;
    }
    onManagerChange();
    await analyzePending();
  }

  /**
   * ゲームを終了して記録を保存したあとに呼ぶ。撮ったエンドの id を写真に付けて、送り係に渡す。
   * 記録から無くなったエンドの写真・読めなかった写真と、ゲームを消した(saved でない)ときの写真は捨てる
   */
  async function releaseForUpload(saved: boolean) {
    const { manager: m, sub: s } = latest.current;
    if (!m || !s) return;
    for (const photo of await listQueuedPhotos(s, m.photoQueueKey)) {
      const endId = saved ? m.endIdAt(photo.roundIndex, photo.endIndex) : null;
      if (endId === null || photo.unreadable) await deleteQueuedPhoto(photo.id);
      else await updateQueuedPhoto(photo.id, (current) => ({ ...current, endId, endMissing: false }));
    }
    window.dispatchEvent(new Event(PHOTOS_RELEASED_EVENT));
  }

  /** まだ送り係に渡していない、この入力で撮った写真(前に終了したときの、送り途中の写真は含まない) */
  async function unreleasedPhotos(): Promise<QueuedPhoto[]> {
    const { manager: m, sub: s } = latest.current;
    if (!m || !s) return [];
    return (await listQueuedPhotos(s, m.photoQueueKey)).filter((photo) => photo.endId === null);
  }

  /** この入力で撮った写真を、別のゲームのキーに付け替える。付け替えた写真のエンドの位置を返す */
  async function moveUnreleased(
    gameKey: string,
  ): Promise<Array<{ roundIndex: number; endIndex: number }>> {
    const photos = await unreleasedPhotos();
    for (const photo of photos) {
      await updateQueuedPhoto(photo.id, (current) => ({ ...current, gameKey }));
    }
    return photos.map(({ roundIndex, endIndex }) => ({ roundIndex, endIndex }));
  }

  /** この入力で撮った写真を捨てる(入力を捨てる・読み直すとき) */
  async function discardUnreleased() {
    for (const photo of await unreleasedPhotos()) await deleteQueuedPhoto(photo.id);
    await reloadQueued();
  }

  useEffect(() => {
    if (!enabled) return;
    void reloadServerPhotos();
    // 送り係が送り終えたら、端末の写真が消えて置き場の写真に替わる
    const onSent = () => {
      void reloadQueued();
      void reloadServerPhotos();
    };
    window.addEventListener(PHOTO_SENT_EVENT, onSent);
    return () => window.removeEventListener(PHOTO_SENT_EVENT, onSent);
    // 開いたときに一度だけ
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [enabled]);

  // 開いたとき・設定を変えたときに、端末の写真を今の設定で処理する
  useEffect(() => {
    if (!enabled) return;
    void syncSettings()
      .catch(() => undefined)
      .then(analyzePending);
    // settings は描くたびに作り直すので、中身(settingsKey)で見る
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [enabled, settingsKey]);

  useOnResume(() => {
    if (enabled) void analyzePending();
  });

  useEffect(() => {
    const urls = previewUrls.current;
    return () => {
      for (const { url } of urls.values()) URL.revokeObjectURL(url);
      if (originalUrl.current) URL.revokeObjectURL(originalUrl.current);
    };
  }, []);

  function previewUrl(photo: QueuedPhoto): string | null {
    if (!photo.preview) return null;
    const cached = previewUrls.current.get(photo.id);
    // IndexedDB から読み直すと Blob は別のものになるので、大きさで同じ画像かを見る(合わせ直すと替わる)
    if (cached?.size === photo.preview.size) return cached.url;
    if (cached) URL.revokeObjectURL(cached.url);
    const url = URL.createObjectURL(photo.preview);
    previewUrls.current.set(photo.id, { size: photo.preview.size, url });
    return url;
  }

  function currentLocal(): QueuedPhoto | null {
    if (!manager) return null;
    const { roundIndex, endIndex } = manager.position;
    return queued.find((photo) => photo.roundIndex === roundIndex && photo.endIndex === endIndex) ?? null;
  }

  function currentServer(): EndPhotoRead | null {
    const endId = manager?.currentEndId ?? null;
    const photo = endId === null ? null : serverPhotos[endId];
    return photo?.status === "processed" ? photo : null;
  }

  /**
   * 手元の写真の、合わせる 4 点。手で合わせていなければ、自動の補正の行列から求める
   * (API の services/photos.py の _alignment_points と同じ)。無いと、的を合わせる画面が写真の中央から始まる
   */
  function localAlignment(local: QueuedPhoto): Array<Point> | null {
    const analysis = local.analysis;
    if (!analysis) return null;
    if (analysis.alignmentPoints) return analysis.alignmentPoints;
    if (!analysis.homography) return null;
    return alignmentPointsOf(analysis.homography.flat(), analysis.width, analysis.height);
  }

  function currentView(): EndPhotoView | null {
    if (!enabled) return null;
    const local = currentLocal();
    if (local) {
      const current = settings !== null && isAnalysisCurrent(local, settings);
      // 処理し直しに失敗したまま処理中の形で出すと、エンドが的を押せないまま残る。前の結果があれば
      // それを出し、無ければ読めなかった写真と同じに出して、撮り直すか手で入れてもらう
      const failed = !current && failedIds.has(local.id);
      // 推測がまだ入っていないエンドは、今の設定で処理し直すまで処理中として出す(前の設定の推測を入れない)。
      // 入れ終えたエンドには推測が入り直らないので、前の結果を出したままにして、的を押せるようにする
      const showResult =
        current ||
        failed ||
        (manager !== null && !manager.needsEstimatesAt(local.roundIndex, local.endIndex));
      return {
        imageUrl: previewUrl(local),
        result: showResult ? local.analysis : null,
        unreadable: local.unreadable || (failed && local.analysis === null),
        alignment: localAlignment(local),
      };
    }
    const server = currentServer();
    if (!server) return null;
    return {
      imageUrl: server.display_url ? photoFileUrl(server.display_url) : null,
      result: {
        rectified: server.rectified,
        displayExtent: server.display_extent,
        estimates: server.estimates,
      },
      unreadable: false,
      alignment: (server.alignment_points as Array<Point> | null) ?? null,
    };
  }

  /** 今のエンドの元の写真の URL(的を手で合わせるとき)。無ければ null */
  async function openOriginal(): Promise<string | null> {
    const local = currentLocal();
    if (!local) {
      const server = currentServer();
      return server ? photoFileUrl(server.original_url) : null;
    }
    const files = await getPhotoFiles(local.id);
    if (!files) return null;
    if (originalUrl.current) URL.revokeObjectURL(originalUrl.current);
    originalUrl.current = URL.createObjectURL(files.original);
    return originalUrl.current;
  }

  /** 今のエンドの写真を、手で合わせた 4 点とゲームの今の設定で処理し直し、推測し直した矢を返す。できなければ投げる */
  async function realign(points: Array<Point>): Promise<PhotoResult["estimates"]> {
    if (!settings) throw new Error("no photo");
    const local = currentLocal();
    if (local) {
      const realigned = await realignQueuedPhoto(local, points, settings);
      if (!realigned?.analysis) throw new Error("photo is gone");
      await reloadQueued();
      return realigned.analysis.estimates;
    }
    const server = currentServer();
    if (!server) throw new Error("no photo");
    const processed = await reanalyzeStoredPhoto(server, { ...settings, alignment: points });
    setServerPhotos((current) => ({ ...current, [processed.end_id]: processed }));
    return processed.estimates;
  }

  return {
    current: currentView(),
    captureError,
    capture,
    releaseForUpload,
    moveUnreleased,
    discardUnreleased,
    openOriginal,
    realign,
  };
}

"use client";

import { useEffect, useRef, useState } from "react";
import { listGamePhotos, photoFileUrl, type EndPhotoRead } from "@/lib/api";
import { useOnResume } from "@/hooks/useOnResume";
import type { ScoreManager } from "@/lib/score/scoreManager";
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
  type QueuedPhoto,
} from "./photoStore";
import { analyzeQueuedPhoto, realignQueuedPhoto } from "./queuedAnalysis";
import { reanalyzeStoredPhoto } from "./storedPhoto";

/** 画面に出す、エンドの写真の今の状態 */
export type EndPhotoStatus =
  /** 端末で的と矢を探している */
  | "analyzing"
  /** 端末で処理を終え、端末に置いている。ゲームを終了したら送る */
  | "stored"
  /** ゲームを終了して、送るのを待っている(送り係が送る) */
  | "waitingToSend"
  /** 置き場の写真。結果を書いてもらっている・処理し直している */
  | "processing"
  | "processed"
  /** 写真を読めなかった(撮り直してもらう) */
  | "failed";

/** 写真の処理の結果のうち、画面に要るもの。端末で処理したものと、API から読んだもののどちらでも同じ形 */
export interface PhotoResult {
  /** 表示の画像が、的を正面から見た形に補正したもの */
  rectified: boolean;
  /** 補正した表示の画像が、的に対する割合で -displayExtent から 1 + displayExtent までを写す */
  displayExtent: number | null;
  /** 推測した矢(確からしい順。x・y は的に対する割合) */
  estimates: Array<{ x: number; y: number; confidence: number }>;
}

export interface EndPhotoView {
  status: EndPhotoStatus;
  /**
   * 出す画像。補正した荒い画像(端末の写真)か、表示の画像(置き場の写真)。処理を終えるまでは null
   * (元の写真は重いので、記入画面では出さない)
   */
  imageUrl: string | null;
  /** 処理の結果。処理を終えるまでは null */
  result: PhotoResult | null;
  /** 的を手で合わせ直せる(処理を終えた写真)。前に合わせた 4 点は initialAlignment */
  alignable: boolean;
  initialAlignment: Array<Point> | null;
  /** 写真が大きすぎて置き場が受け付けなかった */
  tooLarge: boolean;
}

/** 撮った写真を端末に置けなかったわけ。読み込めなかった・大きすぎた */
export type CaptureError = "convertFailed" | "tooLarge";

function serverResult(photo: EndPhotoRead): PhotoResult {
  return {
    rectified: photo.rectified,
    displayExtent: photo.display_extent,
    estimates: photo.estimates,
  };
}

/**
 * 写真モードの記入画面の写真。撮ったら端末(IndexedDB)に置き、その場で処理して推測した矢をエンドに入れる。
 * 送るのはゲームを終了したあと(photoUploader.ts)。
 *
 * 1. 撮ったら端末に置き、エンドに写真の印を付ける
 * 2. 端末で的を補正して矢を推測し(photoAnalysis.ts)、結果と画像を端末に置く。推測した矢はこの時点で
 *    エンドに入る(onAnalyzed)ので、電波が無くても点数を確かめて直し、次のエンドへ進める
 * 3. ゲームを終了したら、保存したエンドの id を写真に付けて送り係に渡す(releaseForUpload)
 *
 * エンドを行き来するときに読むのは、端末の写真の軽い方(結果と荒い画像)だけにする。
 * 開き直したゲームの写真(送り終えたもの)は、置き場から読む。
 * onAnalyzed は、端末で推測し終えたときに、撮ったエンドの位置と推測した矢で呼ぶ
 */
export function usePhotoQueue(
  manager: ScoreManager | null,
  sub: string | null,
  onManagerChange: () => void,
  onAnalyzed: (roundIndex: number, endIndex: number, estimates: PhotoResult["estimates"]) => void,
) {
  const [queued, setQueued] = useState<QueuedPhoto[]>([]);
  const [serverPhotos, setServerPhotos] = useState<Record<number, EndPhotoRead>>({});
  const [captureError, setCaptureError] = useState<CaptureError | null>(null);
  // 荒い画像の URL。写真の id と処理し直した回数ごとに一つ作り、読み直しても作り直さない
  const previewUrls = useRef(new Map<string, string>());
  // 的を合わせるときに開いた、元の写真の URL(一つだけ持ち、次に開くときに返す)
  const originalUrl = useRef<string | null>(null);
  const queuedRef = useRef<QueuedPhoto[]>([]);
  queuedRef.current = queued;
  const analyzing = useRef(false);
  // 処理している間に撮った写真も、続けて処理する
  const again = useRef(false);
  // 置き場にあって結果の無い写真を、処理し直している(同じ写真を二度処理しない)
  const reanalyzing = useRef(new Set<number>());
  const latest = useRef({ manager, sub, onAnalyzed });
  latest.current = { manager, sub, onAnalyzed };

  const enabled = manager !== null && manager.photoPhase !== null && sub !== null;

  function analyzeOptions() {
    const setup = latest.current.manager?.gameSetup;
    // 同じ的に刺さったほかの人の矢と見分けるよう、ゲームの矢の色で探す
    return {
      nockColor: setup?.nockColor ?? null,
      fletchColor: setup?.fletchColor ?? null,
      alignment: null,
    };
  }

  function previewKey(photo: QueuedPhoto) {
    return `${photo.id}:${photo.revision}`;
  }

  async function reloadQueued(): Promise<QueuedPhoto[]> {
    const { manager: m, sub: s } = latest.current;
    if (!m || !s) return [];
    const photos = await listQueuedPhotos(s, m.photoQueueKey);
    // 消えた写真・処理し直す前の画像の URL を返す
    const keep = new Set(photos.map(previewKey));
    for (const [key, url] of previewUrls.current) {
      if (keep.has(key)) continue;
      URL.revokeObjectURL(url);
      previewUrls.current.delete(key);
    }
    setQueued(photos);
    return photos;
  }

  async function refreshServerPhotos() {
    const m = latest.current.manager;
    if (!m || m.gameId === null) return;
    let photos: EndPhotoRead[];
    try {
      photos = await listGamePhotos(m.gameId);
    } catch {
      // 読めなければ前の結果のまま。画面に戻ったときに読み直す
      return;
    }
    setServerPhotos(Object.fromEntries(photos.map((photo) => [photo.end_id, photo])));
    // 送り終えたのに結果を書けていない写真(別の端末で撮った・この端末の控えが消えた)は、置き場の元の写真を処理し直す
    const queuedIds = new Set(queuedRef.current.map((photo) => photo.uploadedPhotoId));
    for (const photo of photos) {
      if (photo.status !== "uploading" || queuedIds.has(photo.id) || reanalyzing.current.has(photo.id)) continue;
      reanalyzing.current.add(photo.id);
      reanalyzeStoredPhoto(photo, analyzeOptions())
        .then((processed) => setServerPhotos((current) => ({ ...current, [processed.end_id]: processed })))
        .catch(() => {
          // 置き場に届いていない・電波が無い・読めない写真。次に読み直したときにまた試す
        })
        .finally(() => reanalyzing.current.delete(photo.id));
    }
  }

  /** 処理を終えていない写真を、撮った順に処理する。処理し終えたら推測した矢をエンドに入れる */
  async function analyzePending() {
    if (analyzing.current) {
      again.current = true;
      return;
    }
    analyzing.current = true;
    try {
      do {
        again.current = false;
        for (const photo of await reloadQueued()) {
          if (photo.analysis || photo.unreadable) continue;
          let analyzed: QueuedPhoto | null;
          try {
            analyzed = await analyzeQueuedPhoto(photo);
          } catch {
            // 処理できなかった(メモリ切れなど)。画面に戻ったときに処理し直す
            continue;
          }
          await reloadQueued();
          if (analyzed?.analysis) {
            latest.current.onAnalyzed(analyzed.roundIndex, analyzed.endIndex, analyzed.analysis.estimates);
          }
        }
      } while (again.current);
    } finally {
      analyzing.current = false;
    }
  }

  /** 今のエンドの写真を撮った。端末に置き、エンドに印を付けて、処理する */
  async function capture(file: File) {
    const { manager: m, sub: s } = latest.current;
    if (!m || !s) return;
    const uploadable = await toUploadable(file);
    if (!uploadable) {
      setCaptureError("convertFailed");
      return;
    }
    if (uploadable.blob.size > PHOTO_MAX_BYTES) {
      setCaptureError("tooLarge");
      return;
    }
    setCaptureError(null);
    const { roundIndex, endIndex } = m.position;
    // 撮り直したら、前の写真の推測で入れた矢を外し、新しい写真の推測を入れ直す
    if (m.currentEndHasPhoto) m.resetEstimates();
    // 送る前に撮り直したら、前の写真は送らない
    for (const photo of queuedRef.current) {
      if (photo.roundIndex === roundIndex && photo.endIndex === endIndex) await deleteQueuedPhoto(photo.id);
    }
    const id = crypto.randomUUID();
    const setup = m.gameSetup;
    await addQueuedPhoto(
      {
        id,
        sub: s,
        gameKey: m.photoQueueKey,
        roundIndex,
        endIndex,
        endId: null,
        contentType: uploadable.contentType,
        size: uploadable.blob.size,
        takenAt: new Date().toISOString(),
        nockColor: setup.nockColor,
        fletchColor: setup.fletchColor,
        analysis: null,
        preview: null,
        revision: 0,
        unreadable: false,
        uploadedPhotoId: null,
        displayKey: null,
      },
      {
        id,
        original: uploadable.blob,
        display: null,
      },
    );
    m.markPhoto();
    onManagerChange();
    await reloadQueued();
    void analyzePending();
  }

  /**
   * ゲームを終了して記録を保存したあとに呼ぶ。撮ったエンドの id を写真に付けて、送り係に渡す。
   * 記録から無くなったエンド(設定でエンドを減らしたなど)の写真と、読めなかった写真は捨てる。
   * ゲームを消した(何も記録しなかった)ときは、写真もすべて捨てる
   */
  async function releaseForUpload(saved: boolean) {
    const { manager: m, sub: s } = latest.current;
    if (!m || !s) return;
    for (const photo of await listQueuedPhotos(s, m.photoQueueKey)) {
      const endId = saved ? m.endIdAt(photo.roundIndex, photo.endIndex) : null;
      if (endId === null || photo.unreadable) {
        await deleteQueuedPhoto(photo.id);
        continue;
      }
      await updateQueuedPhoto(photo.id, (current) => ({ ...current, endId }));
    }
    window.dispatchEvent(new Event(PHOTOS_RELEASED_EVENT));
  }

  // 開いたとき・画面に戻ったときに、処理を終えていない写真を処理し、置き場の写真を読み直す
  useEffect(() => {
    if (!enabled) return;
    void refreshServerPhotos();
    void analyzePending();
    // 送り係が写真を送り終えたら、端末の写真が消えて置き場の写真に替わる
    const onSent = () => {
      void reloadQueued();
      void refreshServerPhotos();
    };
    window.addEventListener(PHOTO_SENT_EVENT, onSent);
    return () => window.removeEventListener(PHOTO_SENT_EVENT, onSent);
    // 開いたときに一度だけ
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [enabled]);

  useOnResume(() => {
    if (!enabled) return;
    void refreshServerPhotos();
    void analyzePending();
  });

  // 画像の URL は、要らなくなったら返す
  useEffect(() => {
    const urls = previewUrls.current;
    return () => {
      for (const url of urls.values()) URL.revokeObjectURL(url);
      urls.clear();
      if (originalUrl.current) URL.revokeObjectURL(originalUrl.current);
    };
  }, []);

  function previewUrl(photo: QueuedPhoto): string | null {
    if (!photo.preview) return null;
    const key = previewKey(photo);
    let url = previewUrls.current.get(key);
    if (!url) {
      url = URL.createObjectURL(photo.preview);
      previewUrls.current.set(key, url);
    }
    return url;
  }

  /** 今のエンドの、端末に置いた写真 */
  function currentLocal(): QueuedPhoto | null {
    if (!manager) return null;
    const { roundIndex, endIndex } = manager.position;
    return (
      [...queued].reverse().find((photo) => photo.roundIndex === roundIndex && photo.endIndex === endIndex) ?? null
    );
  }

  /** 今のエンドの、置き場の写真 */
  function currentServer(): EndPhotoRead | null {
    const endId = manager?.currentEndId ?? null;
    return endId === null ? null : (serverPhotos[endId] ?? null);
  }

  /** 今のエンドの写真。撮っていなければ null */
  function currentView(): EndPhotoView | null {
    if (!manager || !enabled) return null;
    const local = currentLocal();
    if (local) {
      const status: EndPhotoStatus = local.unreadable
        ? "failed"
        : !local.analysis
          ? "analyzing"
          : local.endId === null
            ? "stored"
            : "waitingToSend";
      return {
        status,
        imageUrl: previewUrl(local),
        result: local.analysis
          ? {
              rectified: local.analysis.rectified,
              displayExtent: local.analysis.displayExtent,
              estimates: local.analysis.estimates,
            }
          : null,
        alignable: local.analysis !== null,
        initialAlignment: local.analysis?.alignmentPoints ?? null,
        tooLarge: false,
      };
    }
    const server = currentServer();
    if (!server) return null;
    const processed = server.status === "processed";
    return {
      status: processed ? "processed" : server.status === "failed" ? "failed" : "processing",
      imageUrl: server.display_url ? photoFileUrl(server.display_url) : null,
      result: processed ? serverResult(server) : null,
      alignable: processed,
      initialAlignment: (server.alignment_points as Array<Point> | null) ?? null,
      tooLarge: server.error === "too_large",
    };
  }

  /** 今のエンドの元の写真の URL(的を手で合わせるとき)。無ければ null */
  async function openOriginal(): Promise<string | null> {
    const local = currentLocal();
    if (local) {
      const files = await getPhotoFiles(local.id);
      if (!files) return null;
      if (originalUrl.current) URL.revokeObjectURL(originalUrl.current);
      originalUrl.current = URL.createObjectURL(files.original);
      return originalUrl.current;
    }
    const server = currentServer();
    return server ? photoFileUrl(server.original_url) : null;
  }

  /**
   * 今のエンドの写真を、手で合わせた 4 点で処理し直す。端末の写真は端末で、置き場の写真は置き場で直す。
   * 推測し直した矢を返す
   */
  async function realign(points: Array<Point>): Promise<PhotoResult["estimates"]> {
    const local = currentLocal();
    if (local) {
      const realigned = await realignQueuedPhoto(local, points);
      if (!realigned?.analysis) throw new Error("photo is gone");
      await reloadQueued();
      // 送り係に渡した写真なら、表示の画像と結果を書き直してもらう
      if (local.endId !== null) window.dispatchEvent(new Event(PHOTOS_RELEASED_EVENT));
      return realigned.analysis.estimates;
    }
    const server = currentServer();
    if (!server) throw new Error("no photo");
    const processed = await reanalyzeStoredPhoto(server, { ...analyzeOptions(), alignment: points });
    setServerPhotos((current) => ({ ...current, [processed.end_id]: processed }));
    return processed.estimates;
  }

  return {
    current: currentView(),
    captureError,
    capture,
    realign,
    openOriginal,
    releaseForUpload,
  };
}

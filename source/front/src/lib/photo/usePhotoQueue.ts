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
import { analyzeQueuedPhoto } from "./queuedAnalysis";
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

/**
 * 写真モードの記入画面の写真。
 *
 * 撮ったら端末(photoStore.ts)に置き、端末で処理する(推測した矢は、useScoreGame が今のエンドに入れる)。
 * 処理の途中で画面を閉じたら、次に開いたときに続きを処理する。送るのはゲームを終了したあと
 * (releaseForUpload で送り係に渡す)。送り終えた写真は置き場から読む
 */
export function usePhotoQueue(manager: ScoreManager | null, sub: string | null, onManagerChange: () => void) {
  const [queued, setQueued] = useState<QueuedPhoto[]>([]);
  const [serverPhotos, setServerPhotos] = useState<Record<number, EndPhotoRead>>({});
  const [captureError, setCaptureError] = useState<CaptureError | null>(null);
  // 荒い画像の URL。写真ごとに一つ作り、読み直しても作り直さない
  const previewUrls = useRef(new Map<string, { size: number; url: string }>());
  // 的を合わせるときに開いた元の写真の URL。次に開くときに返す
  const originalUrl = useRef<string | null>(null);
  const analyzing = useRef(false);
  const latest = useRef({ manager, sub });
  latest.current = { manager, sub };

  const enabled = manager !== null && manager.photoPhase !== null && sub !== null;

  async function reloadQueued(): Promise<QueuedPhoto[]> {
    const { manager: m, sub: s } = latest.current;
    if (!m || !s) return [];
    const photos = await listQueuedPhotos(s, m.photoQueueKey);
    setQueued(photos);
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

  /** 処理を終えていない写真を、撮った順に処理する。処理できなかった写真は、次に開いたときに処理し直す */
  async function analyzePending() {
    if (analyzing.current) return;
    analyzing.current = true;
    const tried = new Set<string>();
    try {
      for (;;) {
        // 処理している間に撮った写真も続けて処理する
        const next = (await reloadQueued()).find(
          (photo) => !photo.analysis && !photo.unreadable && !tried.has(photo.id),
        );
        if (!next) break;
        tried.add(next.id);
        await analyzeQueuedPhoto(next).catch(() => null);
      }
    } finally {
      analyzing.current = false;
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
    if (m.currentEndHasPhoto) m.resetEstimates();
    for (const photo of queued) {
      if (photo.roundIndex === roundIndex && photo.endIndex === endIndex) await deleteQueuedPhoto(photo.id);
    }
    await addQueuedPhoto(
      {
        id: crypto.randomUUID(),
        sub: s,
        gameKey: m.photoQueueKey,
        roundIndex,
        endIndex,
        endId: null,
        contentType: uploadable.contentType,
        takenAt: new Date().toISOString(),
        nockColor: m.gameSetup.nockColor,
        fletchColor: m.gameSetup.fletchColor,
        analysis: null,
        preview: null,
        unreadable: false,
      },
      uploadable.blob,
    );
    m.markPhoto();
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
      else await updateQueuedPhoto(photo.id, (current) => ({ ...current, endId }));
    }
    window.dispatchEvent(new Event(PHOTOS_RELEASED_EVENT));
  }

  useEffect(() => {
    if (!enabled) return;
    void reloadServerPhotos();
    void analyzePending();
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
      return {
        imageUrl: previewUrl(local),
        result: local.analysis,
        unreadable: local.unreadable,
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

  /** 今のエンドの写真を、手で合わせた 4 点で処理し直し、推測し直した矢を返す。できなければ投げる */
  async function realign(points: Array<Point>): Promise<PhotoResult["estimates"]> {
    const local = currentLocal();
    if (local) {
      const realigned = await analyzeQueuedPhoto(local, points);
      if (!realigned?.analysis) throw new Error("photo is gone");
      await reloadQueued();
      return realigned.analysis.estimates;
    }
    const server = currentServer();
    if (!server || !manager) throw new Error("no photo");
    const { nockColor, fletchColor } = manager.gameSetup;
    const processed = await reanalyzeStoredPhoto(server, { nockColor, fletchColor, alignment: points });
    setServerPhotos((current) => ({ ...current, [processed.end_id]: processed }));
    return processed.estimates;
  }

  return {
    current: currentView(),
    captureError,
    capture,
    releaseForUpload,
    openOriginal,
    realign,
  };
}

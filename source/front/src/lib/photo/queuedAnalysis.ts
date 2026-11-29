/**
 * 端末に置いた写真(photoStore.ts)を、端末で処理して結果と画像を置き直す。
 * 記入画面(usePhotoQueue.ts)と送り係(photoUploader.ts)のどちらからも呼ぶので、同じ写真を二度処理しない
 */

import type { Point } from "./alignment";
import { analyzePhoto, PhotoUnreadableError, type PhotoAnalysisResult } from "./photoAnalysis";
import { getPhotoFiles, updatePhotoFiles, updateQueuedPhoto, type QueuedPhoto } from "./photoStore";

const running = new Map<string, Promise<QueuedPhoto | null>>();

async function analyzeOriginal(
  photo: QueuedPhoto,
  alignment: ReadonlyArray<Point> | null,
): Promise<PhotoAnalysisResult | null> {
  const files = await getPhotoFiles(photo.id);
  if (!files) return null;
  return analyzePhoto(files.original, {
    nockColor: photo.nockColor,
    fletchColor: photo.fletchColor,
    alignment,
  });
}

/** 結果と画像を置き直す。写真が消えていれば(処理の間に撮り直した)null */
async function store(
  photo: QueuedPhoto,
  result: PhotoAnalysisResult,
  change: (current: QueuedPhoto) => Partial<QueuedPhoto>,
): Promise<QueuedPhoto | null> {
  const { display, preview, ...analysis } = result;
  await updatePhotoFiles(photo.id, (files) => ({ ...files, display }));
  return updateQueuedPhoto(photo.id, (current) => ({ ...current, analysis, preview, ...change(current) }));
}

/**
 * 処理を終えていない写真を処理する。済んだ写真(読めなかった写真を含む)はそのまま返す。
 * 写真が消えていれば null。処理できなかった(メモリ切れなど)ときは投げる
 */
export function analyzeQueuedPhoto(photo: QueuedPhoto): Promise<QueuedPhoto | null> {
  if (photo.analysis || photo.unreadable) return Promise.resolve(photo);
  let task = running.get(photo.id);
  if (!task) {
    task = (async () => {
      let result: PhotoAnalysisResult | null;
      try {
        result = await analyzeOriginal(photo, null);
      } catch (e) {
        if (!(e instanceof PhotoUnreadableError)) throw e;
        return updateQueuedPhoto(photo.id, (current) => ({ ...current, unreadable: true }));
      }
      if (!result) return null;
      return store(photo, result, () => ({}));
    })().finally(() => running.delete(photo.id));
    running.set(photo.id, task);
  }
  return task;
}

/**
 * 写真の的を、手で合わせた 4 点で処理し直す。送り終えた写真なら、表示の画像を送り直して結果を書き直すよう
 * 印を付ける(送り係が拾う)。写真が消えていれば null
 */
export async function realignQueuedPhoto(
  photo: QueuedPhoto,
  points: ReadonlyArray<Point>,
): Promise<QueuedPhoto | null> {
  const result = await analyzeOriginal(photo, points);
  if (!result) return null;
  return store(photo, result, (current) => ({
    revision: current.revision + 1,
    unreadable: false,
    displayKey: null,
  }));
}

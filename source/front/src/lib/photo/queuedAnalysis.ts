/**
 * 端末に置いた写真(photoStore.ts)を端末で処理し、結果と画像を置く。
 * 記入画面(usePhotoQueue.ts)と送り係(photoUploader.ts)のどちらからも呼ぶので、同じ写真を同時に二度処理しない
 */

import type { Point } from "./alignment";
import { analyzePhoto, PhotoUnreadableError } from "./photoAnalysis";
import { getPhotoFiles, updateQueuedPhoto, type QueuedPhoto } from "./photoStore";

const running = new Map<string, Promise<QueuedPhoto | null>>();

async function analyze(photo: QueuedPhoto, alignment: ReadonlyArray<Point> | null): Promise<QueuedPhoto | null> {
  const files = await getPhotoFiles(photo.id);
  if (!files) return null;
  try {
    const { display, preview, ...analysis } = await analyzePhoto(files.original, {
      nockColor: photo.nockColor,
      fletchColor: photo.fletchColor,
      alignment,
    });
    return updateQueuedPhoto(photo.id, (current) => ({ ...current, analysis, preview, unreadable: false }), display);
  } catch (e) {
    if (!(e instanceof PhotoUnreadableError)) throw e;
    return updateQueuedPhoto(photo.id, (current) => ({ ...current, unreadable: true }));
  }
}

/**
 * 写真を処理する。済んでいれば(読めなかった写真も)そのまま返す。alignment を渡せば、手で合わせた 4 点で
 * 処理し直す。写真が消えていれば null。処理できなかった(メモリ切れなど)ときは投げる
 */
export function analyzeQueuedPhoto(
  photo: QueuedPhoto,
  alignment: ReadonlyArray<Point> | null = null,
): Promise<QueuedPhoto | null> {
  if (alignment) return analyze(photo, alignment);
  if (photo.analysis || photo.unreadable) return Promise.resolve(photo);
  let task = running.get(photo.id);
  if (!task) {
    task = analyze(photo, null).finally(() => running.delete(photo.id));
    running.set(photo.id, task);
  }
  return task;
}

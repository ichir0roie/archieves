/**
 * 終了したゲームの写真(エンドの id が付いたもの)を、端末(photoStore.ts)から一枚送る。
 * 処理を終えていなければ処理してから、写真を受け付けてもらい、元の写真と表示の画像を置き場へ送って
 * 結果を書き、端末から消す。途中で止まったら、次は受け付けからやり直す(受け付けは前の写真と置き換える)
 */

import { savePhotoAnalysis, startPhotoUpload, uploadPhotoFile } from "@/lib/api";
import { analyzeQueuedPhoto } from "./queuedAnalysis";
import { deleteQueuedPhoto, getPhotoFiles, type QueuedPhoto } from "./photoStore";
import { toAnalysisWrite } from "./storedPhoto";

/** 送る写真が増えた(ゲームを終了した)。送り係(PhotoUploadStatus)がすぐ送り始める */
export const PHOTOS_RELEASED_EVENT = "archieves:photos-released";
/** 写真を一枚送り終えた。開いている記入画面が、置き場の写真を読み直す */
export const PHOTO_SENT_EVENT = "archieves:photo-sent";

/** 一枚送る。送れなければ false(端末に残し、次の機会に送り直す) */
export async function sendQueuedPhoto(queued: QueuedPhoto): Promise<boolean> {
  try {
    const photo = await analyzeQueuedPhoto(queued);
    const files = photo && (await getPhotoFiles(photo.id));
    if (!photo || !files || photo.endId === null) return true;
    if (!photo.analysis || !files.display) {
      // 読めない写真は送っても使えないので捨てる
      await deleteQueuedPhoto(photo.id);
      return true;
    }
    const started = await startPhotoUpload(photo.endId, photo.contentType, files.original.size, files.display.size);
    await uploadPhotoFile(started.upload_url, started.upload_headers, files.original);
    await uploadPhotoFile(started.display.upload_url, started.display.upload_headers, files.display);
    await savePhotoAnalysis(started.photo.id, toAnalysisWrite(photo.analysis, started.display.display_key));
    await deleteQueuedPhoto(photo.id);
    window.dispatchEvent(new Event(PHOTO_SENT_EVENT));
    return true;
  } catch {
    return false;
  }
}

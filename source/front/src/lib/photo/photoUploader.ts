/**
 * 終了したゲームの写真を、端末(photoStore.ts)から撮った順に一枚ずつ送る。
 *
 * 撮っている間は送らず(記入画面を軽くし、電波の弱い所でも撮って進めるように)、ゲームを終了して
 * エンドの id が付いた写真(QueuedPhoto.endId)だけを送る。送るのは画面を開いている間だけなので、
 * どの画面でも動くよう、画面の枠(PhotoUploadStatus.tsx)が回す。
 *
 * 1. 処理を終えていなければ処理する(終了の前に処理し終えなかった写真)
 * 2. 写真を受け付けてもらい、元の写真と表示の画像を置き場へ送り、結果を書く
 * 3. 済んだら端末から消す
 */

import { ApiError, savePhotoAnalysis, startDisplayUpload, startPhotoUpload, uploadPhotoFile } from "@/lib/api";
import { analyzeQueuedPhoto } from "./queuedAnalysis";
import { deleteQueuedPhoto, getPhotoFiles, getQueuedPhoto, updateQueuedPhoto, type QueuedPhoto } from "./photoStore";
import { toAnalysisWrite } from "./storedPhoto";

/** 送る写真が増えた(ゲームを終了した)。送り係がすぐ送り始める */
export const PHOTOS_RELEASED_EVENT = "archieves:photos-released";
/** 写真を一枚送り終えた。開いている記入画面が、置き場の写真を読み直す */
export const PHOTO_SENT_EVENT = "archieves:photo-sent";

/**
 * done: 送り終えた(か、送れない写真を捨てた)。again: 送っている間に的を合わせ直したので、もう一度書く。
 * notProcessed: 送り終えたが、結果を書けなかった(元の写真は置き場にあるので、後の写真を送ってよい)。
 * notSent: 送れなかった(電波が無いなど)。後の写真も送らずに待つ
 */
export type SendResult = "done" | "again" | "notProcessed" | "notSent";

export async function sendQueuedPhoto(queued: QueuedPhoto): Promise<SendResult> {
  if (queued.endId === null) return "notSent";
  let photo: QueuedPhoto | null;
  try {
    photo = await analyzeQueuedPhoto(queued);
  } catch {
    // 処理できなかった(メモリ切れなど)。次の機会に処理し直す
    return "notSent";
  }
  if (!photo) return "done";
  const files = await getPhotoFiles(photo.id);
  if (photo.unreadable || !photo.analysis || !files?.display || photo.endId === null) {
    // 読めない写真は送っても使えないので捨てる(撮り直してもらう文言は撮ったときに出している)
    await deleteQueuedPhoto(photo.id);
    return "done";
  }
  const { id, endId, revision } = photo;
  let photoId = photo.uploadedPhotoId;
  let displayKey = photo.displayKey;
  try {
    if (photoId === null) {
      const started = await startPhotoUpload(endId, photo.contentType, files.original.size, files.display.size);
      await uploadPhotoFile(started.upload_url, started.upload_headers, files.original);
      await uploadPhotoFile(started.display.upload_url, started.display.upload_headers, files.display);
      const uploadedId = started.photo.id;
      const uploadedKey = started.display.display_key;
      photoId = uploadedId;
      displayKey = uploadedKey;
      await updateQueuedPhoto(id, (current) => ({
        ...current,
        uploadedPhotoId: uploadedId,
        // 送っている間に合わせ直していれば、新しい表示の画像を送り直す
        displayKey: current.revision === revision ? uploadedKey : null,
      }));
    } else if (displayKey === null) {
      // 元の写真は送り終えていて、表示の画像だけを送る(的を合わせ直した・表示の画像を API が作っていたころの写真)
      const target = await startDisplayUpload(photoId, files.display.size);
      await uploadPhotoFile(target.upload_url, target.upload_headers, files.display);
      const uploadedKey = target.display_key;
      displayKey = uploadedKey;
      await updateQueuedPhoto(id, (current) => ({
        ...current,
        displayKey: current.revision === revision ? uploadedKey : null,
      }));
    }
  } catch {
    return "notSent";
  }
  try {
    await savePhotoAnalysis(photoId, toAnalysisWrite(photo.analysis, displayKey));
  } catch (e) {
    // 送ったはずの写真が置き場に無い。次は送り直す
    if (e instanceof ApiError && e.status === 409) {
      await updateQueuedPhoto(id, (current) => ({ ...current, uploadedPhotoId: null, displayKey: null }));
      return "notSent";
    }
    return "notProcessed";
  }
  const latest = await getQueuedPhoto(id);
  if (latest && latest.revision !== revision) return "again";
  await deleteQueuedPhoto(id);
  window.dispatchEvent(new Event(PHOTO_SENT_EVENT));
  return "done";
}

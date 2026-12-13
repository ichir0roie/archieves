/**
 * 終了したゲームの写真(エンドの id が付いたもの)を、端末(photoStore.ts)から一枚送る。
 * 処理を終えていなければ処理してから、写真を受け付けてもらい、元の写真と表示の画像を置き場へ送って
 * 結果を書き、端末から消す。途中で止まったら、次は受け付けからやり直す(受け付けは前の写真と置き換える)
 */

import { savePhotoAnalysis, startPhotoUpload, uploadPhotoFile } from "@/lib/api";
import { analyzeQueuedPhoto, isAnalysisCurrent } from "./queuedAnalysis";
import { deleteQueuedPhoto, getPhotoFiles, listQueuedPhotos, type QueuedPhoto } from "./photoStore";
import { toAnalysisWrite } from "./storedPhoto";

/** 送る写真が増えた(ゲームを終了した)。送り係(PhotoUploadStatus)がすぐ送り始める */
export const PHOTOS_RELEASED_EVENT = "archieves:photos-released";
/** 写真を一枚送り終えた。開いている記入画面が、置き場の写真を読み直す */
export const PHOTO_SENT_EVENT = "archieves:photo-sent";

/** 送っている間に手で合わせ直されたら送り直す。これを超えて変わり続けるときは、次の機会に回す */
const MAX_SEND_ATTEMPTS = 3;

/**
 * 端末の今の控えを id で読む。送り係は一覧を読んだ時点の控えを渡してくるので、そのまま使うと
 * その後に記入画面で処理・合わせ直した結果を取りこぼす
 */
async function readLatest(queued: QueuedPhoto): Promise<QueuedPhoto | null> {
  const photos = await listQueuedPhotos(queued.sub, queued.gameKey);
  return photos.find((photo) => photo.id === queued.id) ?? null;
}

/**
 * 一枚送る。送れなければ false(端末に残し、次の機会に送り直す)。
 * 処理し直しが一時的な失敗(Worker の時間切れなど)で投げても、前のバージョン・設定で済んだ結果があれば
 * それで送る。処理し直せるまで送りを止めると、その端末で毎回落ちる写真がいつまでも届かない
 */
export async function sendQueuedPhoto(queued: QueuedPhoto): Promise<boolean> {
  try {
    for (let attempt = 0; attempt < MAX_SEND_ATTEMPTS; attempt += 1) {
      const latest = await readLatest(queued);
      if (!latest || latest.endId === null) return true;
      let photo: QueuedPhoto | null;
      let fellBack = false;
      try {
        photo = await analyzeQueuedPhoto(latest);
      } catch (e) {
        if (!latest.analysis) throw e;
        photo = latest;
        fellBack = true;
      }
      const files = photo && (await getPhotoFiles(photo.id));
      if (!photo || !files || photo.endId === null) return true;
      if (photo.unreadable) {
        // 読めない写真は送っても使えないので捨てる
        await deleteQueuedPhoto(photo.id);
        return true;
      }
      // 処理している間に記入画面で設定が変わると、結果の無いまま・前の設定の結果のまま返ってくる。
      // 捨てずに読み直し、今の設定で処理し直す
      if (!photo.analysis || (!fellBack && !isAnalysisCurrent(photo))) continue;
      if (!files.display) {
        // 表示の画像は結果と一緒に置くので、無いのは壊れた控え。送っても使えないので捨てる
        await deleteQueuedPhoto(photo.id);
        return true;
      }
      const started = await startPhotoUpload(
        photo.endId,
        photo.contentType,
        files.original.size,
        files.display.size,
      );
      await uploadPhotoFile(started.upload_url, started.upload_headers, files.original);
      await uploadPhotoFile(started.display.upload_url, started.display.upload_headers, files.display);
      await savePhotoAnalysis(started.photo.id, toAnalysisWrite(photo.analysis, started.display.display_key));
      // 送っている間に合わせ直されていたら、消さずに新しい結果で送り直す(受け付けは前の写真と置き換える)
      const after = await readLatest(queued);
      if (after && JSON.stringify(after.analysis) !== JSON.stringify(photo.analysis)) continue;
      await deleteQueuedPhoto(photo.id);
      window.dispatchEvent(new Event(PHOTO_SENT_EVENT));
      return true;
    }
    return false;
  } catch {
    return false;
  }
}

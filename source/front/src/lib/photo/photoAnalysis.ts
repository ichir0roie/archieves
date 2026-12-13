/**
 * 写真モードの写真の処理(的の補正と矢の推測)を、ブラウザで行う。
 *
 * 撮ったその場で処理して推測の印を出し、電波が無くても次のエンドへ進めるようにする。処理は重い
 * (12MP の写真で数秒)ので Web Worker で回し、Worker を使えないブラウザでは画面の側で回す。
 * API には、元の写真・表示の画像と一緒に結果を送り、置いてもらうだけにする。
 */

import type { AnalyzeOptions } from "./vision/analyze";
import { analyzePhotoBlob, PhotoUnreadableError, type PhotoAnalysisResult } from "./vision/decode";

export { PhotoUnreadableError, type PhotoAnalysisResult };
export type { AnalyzeOptions };

export type AnalysisRequest = { blob: Blob; options: AnalyzeOptions };
export type AnalysisResponse =
  | { ok: true; result: PhotoAnalysisResult }
  | {
      ok: false;
      unreadable: boolean;
      /** Worker では回せない環境だった。画面の側でなら回せる */
      retryOnMain: boolean;
      message: string;
    };

/**
 * Worker の返事を待つ上限(ミリ秒)。処理は 12MP の写真で数秒、遅い端末でも十数秒なので、その数倍を取る。
 * 端末がメモリの不足で Worker を落とすと onerror も来ないことがあり、上限が無いと待ち続けて、
 * そのエンドの写真がいつまでも処理中のままになる
 */
const WORKER_TIMEOUT_MS = 60_000;

/** Worker が上限の時間までに返事をしなかった。写真のせいではないので、あとでやり直す */
class PhotoWorkerTimeoutError extends Error {}

function runInWorker(request: AnalysisRequest): Promise<AnalysisResponse> | null {
  let worker: Worker;
  try {
    worker = new Worker(new URL("./photoAnalysis.worker.ts", import.meta.url), { type: "module" });
  } catch {
    return null;
  }
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => {
      worker.terminate();
      reject(new PhotoWorkerTimeoutError(`photo worker did not answer in ${WORKER_TIMEOUT_MS} ms`));
    }, WORKER_TIMEOUT_MS);
    worker.onmessage = (event: MessageEvent<AnalysisResponse>) => {
      clearTimeout(timer);
      worker.terminate();
      resolve(event.data);
    };
    worker.onerror = (event) => {
      clearTimeout(timer);
      worker.terminate();
      reject(new Error(event.message || "photo worker failed"));
    };
    worker.postMessage(request);
  });
}

/**
 * 写真を処理する。読めない写真は PhotoUnreadableError。メモリ切れ・Worker の時間切れなど一時的な失敗は、
 * そのほかの Error で投げる(呼ぶ側があとでやり直す)。
 * 一枚ずつ Worker を起こして終わったら閉じる(写真は数十秒に一枚なので、起こす手間は小さい)
 */
export async function analyzePhoto(blob: Blob, options: AnalyzeOptions): Promise<PhotoAnalysisResult> {
  let response: AnalysisResponse | null = null;
  try {
    response = await runInWorker({ blob, options });
  } catch (e) {
    // 時間切れは Worker が落とされたか止まったため。画面の側で同じ重い処理をすると、画面ごと落ちかねない
    if (e instanceof PhotoWorkerTimeoutError) throw e;
    // Worker の中で OffscreenCanvas などが使えなかった。画面の側でやり直す
    response = null;
  }
  if (response === null) return analyzePhotoBlob(blob, options);
  if (response.ok) return response.result;
  if (response.unreadable) throw new PhotoUnreadableError(response.message);
  // OffscreenCanvas が無いなど Worker では回せなかったときだけ、画面の側でやり直す。メモリ切れなど一時的な失敗は、
  // 時間切れと同じく画面の側で同じ重い処理をすると画面ごと落ちかねないので、投げてあとでやり直させる
  if (response.retryOnMain) return analyzePhotoBlob(blob, options);
  throw new Error(response.message);
}

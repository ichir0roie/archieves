/**
 * 端末に置いた写真(photoStore.ts)を端末で処理し、結果と画像を置く。
 * 記入画面(usePhotoQueue.ts)と送り係(photoUploader.ts)のどちらからも呼ぶので、同じ写真を同じ設定で同時に二度処理しない
 */

import type { Point } from "./alignment";
import { analyzePhoto, PhotoUnreadableError } from "./photoAnalysis";
import { getPhotoFiles, updateQueuedPhoto, type AnalysisSettings, type QueuedPhoto } from "./photoStore";
import { ANALYZER_VERSION } from "./vision/analyze";

// 写真と設定ごと。設定を変えたあとに呼ばれたら、前の設定で処理している途中の結果を使い回さない
const running = new Map<string, Promise<QueuedPhoto | null>>();

/** 写真に持たせた、処理に使う設定 */
export function settingsOf(photo: QueuedPhoto): AnalysisSettings {
  return {
    nockColor: photo.nockColor,
    fletchColor: photo.fletchColor,
    targetDiameterCm: photo.targetDiameterCm,
  };
}

export function sameSettings(a: AnalysisSettings, b: AnalysisSettings): boolean {
  return (
    a.nockColor === b.nockColor &&
    a.fletchColor === b.fletchColor &&
    a.targetDiameterCm === b.targetDiameterCm
  );
}

function sameAlignment(a: ReadonlyArray<Point> | null, b: ReadonlyArray<Point> | null): boolean {
  return JSON.stringify(a) === JSON.stringify(b);
}

/** 済んだ結果が、今の処理(ANALYZER_VERSION)とその設定で出したものか。違えば処理し直す */
export function isAnalysisCurrent(photo: QueuedPhoto, settings: AnalysisSettings = settingsOf(photo)): boolean {
  return (
    photo.analysis !== null &&
    photo.analysis.analyzerVersion === ANALYZER_VERSION &&
    photo.analyzedWith !== null &&
    sameSettings(photo.analyzedWith, settings)
  );
}

/**
 * manual は、人が合わせた 4 点で処理し直すとき。そうでなければ、処理している間に手で合わせ直された
 * 結果や、設定が変わった写真を、前の 4 点・設定で出した結果で上書きしない
 */
async function analyze(
  photo: QueuedPhoto,
  settings: AnalysisSettings,
  alignment: ReadonlyArray<Point> | null,
  manual: boolean,
): Promise<QueuedPhoto | null> {
  const files = await getPhotoFiles(photo.id);
  if (!files) return null;
  try {
    const { display, preview, ...analysis } = await analyzePhoto(files.original, {
      ...settings,
      alignment,
    });
    return updateQueuedPhoto(
      photo.id,
      (current) => {
        if (
          !manual &&
          (!sameAlignment(current.analysis?.alignmentPoints ?? null, alignment) ||
            !sameSettings(settingsOf(current), settings))
        ) {
          return null;
        }
        return {
          ...current,
          ...(manual ? settings : {}),
          analysis,
          analyzedWith: settings,
          preview,
          unreadable: false,
        };
      },
      display,
    );
  } catch (e) {
    if (!(e instanceof PhotoUnreadableError)) throw e;
    return updateQueuedPhoto(photo.id, (current) =>
      !manual && !sameSettings(settingsOf(current), settings)
        ? null
        : {
            ...current,
            unreadable: true,
          },
    );
  }
}

/**
 * 写真を処理する。写真に持たせた設定で今の処理が済んでいれば(読めなかった写真も)そのまま返す。
 * 設定か ANALYZER_VERSION が違えば、手で合わせた 4 点があればそれを保って処理し直す。写真が消えていれば null。
 * 処理している間に写真の設定が変わったら、書かずに今の写真(結果の無い・前の設定の結果のまま)を返す。
 * 処理できなかった(メモリ切れなど)ときは投げる。手で合わせ直すのは realignQueuedPhoto
 */
export function analyzeQueuedPhoto(photo: QueuedPhoto): Promise<QueuedPhoto | null> {
  if (photo.unreadable || isAnalysisCurrent(photo)) return Promise.resolve(photo);
  const settings = settingsOf(photo);
  const key = JSON.stringify([
    photo.id,
    settings,
  ]);
  let task = running.get(key);
  if (!task) {
    task = analyze(photo, settings, photo.analysis?.alignmentPoints ?? null, false).finally(() =>
      running.delete(key),
    );
    running.set(key, task);
  }
  return task;
}

/** 手で合わせた 4 点と settings(ゲームの今の設定)で処理し直し、settings を写真の設定にする */
export function realignQueuedPhoto(
  photo: QueuedPhoto,
  alignment: ReadonlyArray<Point>,
  settings: AnalysisSettings,
): Promise<QueuedPhoto | null> {
  return analyze(photo, settings, alignment, true);
}

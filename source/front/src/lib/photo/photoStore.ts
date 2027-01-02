/**
 * 写真モードで撮った写真を、送り終えるまで端末(IndexedDB)に置く。localStorage は数 MB で写真が入らないので使わない。
 *
 * 置き場は二つに分ける。記入画面はエンドを行き来するたびに写真を読むので、そこで読むのは軽い方
 * (結果と荒い画像。QueuedPhoto)だけにし、重い方(元の写真と表示の画像。PhotoFiles)は処理するとき・
 * 的を合わせるとき・送るときにだけ読む。
 * IndexedDB を開けない(プライベートブラウズなど)ときは、画面を開いている間だけメモリに置く。
 */

import type { ArrowColor } from "@/lib/api/schemas";
import type { PhotoAnalysisResult } from "./photoAnalysis";

/**
 * 送る写真の大きさの上限(app/core/photos.py の PHOTO_MAX_BYTES と揃える)。超える写真は API が
 * 受け付けで弾き、送り直しても通らないので、撮ったときに断る
 */
export const PHOTO_MAX_BYTES = 30 * 1024 * 1024;

/** 送る写真の形式。API が受けるもの(app/core/photos.py の PHOTO_EXTENSIONS) */
export type PhotoContentType = "image/jpeg" | "image/png" | "image/webp";

/** 端末で処理した結果(画像は分けて置く) */
export type QueuedAnalysis = Omit<PhotoAnalysisResult, "display" | "preview">;

/** 写真を処理するときに渡す、ゲームの設定 */
export interface AnalysisSettings {
  /** ほかの人の矢と見分ける、ゲームの矢の色 */
  nockColor: string | null;
  fletchColor: ArrowColor | null;
  /** 的の直径(cm)。分からなければ null */
  targetDiameterCm: number | null;
}

/**
 * 置いた写真の軽い方。
 *
 * AnalysisSettings(ノックの色・的の大きさ)は、この写真を処理するときに使うゲームの設定。撮ったときの値を
 * 入れ、記入画面がゲームの今の設定に合わせ直す(usePhotoQueue.ts)。終了したあとに送り係が処理するときにも使う
 */
export interface QueuedPhoto extends AnalysisSettings {
  id: string;
  /** 撮った人(ログインの sub) */
  sub: string;
  /** どのゲームの写真か(ScoreManager.photoQueueKey) */
  gameKey: string;
  /** 撮ったエンドの位置 */
  roundIndex: number;
  endIndex: number;
  /** 撮ったエンドの id。ゲームを終了したときに付け、付いた写真を送る。終了するまでは null */
  endId: number | null;
  contentType: PhotoContentType;
  takenAt: string;
  /** 端末で処理した結果。処理を終えるまでは null */
  analysis: QueuedAnalysis | null;
  /** analysis を出したときの設定。今の設定と違えば処理し直す(queuedAnalysis.ts) */
  analyzedWith: AnalysisSettings | null;
  /** 記入画面で出す荒い画像。処理を終えるまでは null */
  preview: Blob | null;
  /** 写真を読めなかった(撮り直してもらう)。送らない */
  unreadable: boolean;
  /**
   * 送ろうとしたら、撮ったエンドがゴミ箱の中だった。ゲームを戻せば送れるので端末に残す。
   * 送り直すのは、アプリを開いたときと、ゴミ箱から戻したときだけ(PhotoUploadStatus.tsx)
   */
  endMissing: boolean;
}

/** 置いた写真の重い方 */
export interface PhotoFiles {
  id: string;
  /** 撮った元の写真 */
  original: Blob;
  /** 処理で作った表示の画像(置き場へ送る)。処理を終えるまでは null */
  display: Blob | null;
}

const DB_NAME = "archieves-photos";
const PHOTOS = "queuedPhotos";
const FILES = "photoFiles";

let opening: Promise<IDBDatabase | null> | null = null;
const memoryPhotos = new Map<string, QueuedPhoto>();
const memoryFiles = new Map<string, PhotoFiles>();

function open(): Promise<IDBDatabase | null> {
  opening ??= new Promise((resolve) => {
    try {
      const request = indexedDB.open(DB_NAME, 2);
      request.onupgradeneeded = () => {
        const db = request.result;
        // バージョン 1(撮りながら送っていたころ)の写真は形が違うので捨てる。撮ったときに送っていたので、残っていても少ない
        for (const name of [...db.objectStoreNames]) db.deleteObjectStore(name);
        db.createObjectStore(PHOTOS, { keyPath: "id" });
        db.createObjectStore(FILES, { keyPath: "id" });
      };
      request.onsuccess = () => resolve(request.result);
      request.onerror = () => resolve(null);
    } catch {
      resolve(null);
    }
  });
  return opening;
}

/** 前のバージョンで置いた写真には、targetDiameterCm・analyzedWith・endMissing が無い */
type StoredQueuedPhoto = Omit<QueuedPhoto, "targetDiameterCm" | "analyzedWith" | "endMissing"> &
  Partial<Pick<QueuedPhoto, "targetDiameterCm" | "analyzedWith" | "endMissing">>;

function normalize(photo: StoredQueuedPhoto): QueuedPhoto {
  return {
    ...photo,
    endMissing: photo.endMissing ?? false,
    targetDiameterCm: photo.targetDiameterCm ?? null,
    // 前のバージョンは、撮ったときの色で処理し、的の大きさは渡していなかった
    analyzedWith:
      photo.analyzedWith !== undefined
        ? photo.analyzedWith
        : photo.analysis
          ? {
              nockColor: photo.nockColor,
              fletchColor: photo.fletchColor,
              targetDiameterCm: null,
            }
          : null,
  };
}

function request<T>(action: () => IDBRequest<T>): Promise<T> {
  return new Promise((resolve, reject) => {
    const req = action();
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}

function done(transaction: IDBTransaction): Promise<void> {
  return new Promise((resolve, reject) => {
    transaction.oncomplete = () => resolve();
    transaction.onerror = () => reject(transaction.error);
    transaction.onabort = () => reject(transaction.error);
  });
}

/** 撮った写真を置く */
export async function addQueuedPhoto(photo: QueuedPhoto, original: Blob): Promise<void> {
  const files: PhotoFiles = { id: photo.id, original, display: null };
  const db = await open();
  if (db === null) {
    memoryPhotos.set(photo.id, photo);
    memoryFiles.set(photo.id, files);
    return;
  }
  const transaction = db.transaction([PHOTOS, FILES], "readwrite");
  transaction.objectStore(PHOTOS).put(photo);
  transaction.objectStore(FILES).put(files);
  await done(transaction);
}

/**
 * 軽い方を書き換え、表示の画像を渡せば重い方にも置く。読んでから書くまでを一つのトランザクションにし、
 * その間に消えた(撮り直した・送り終えた)写真は書き戻さない。消えていれば null。
 * change が null を返せば何も書かず、今の写真を返す
 */
export async function updateQueuedPhoto(
  id: string,
  change: (photo: QueuedPhoto) => QueuedPhoto | null,
  display: Blob | null = null,
): Promise<QueuedPhoto | null> {
  const db = await open();
  if (db === null) {
    const stored = memoryPhotos.get(id);
    const files = memoryFiles.get(id);
    if (!stored || !files) return null;
    const current = normalize(stored);
    const next = change(current);
    if (!next) return current;
    memoryPhotos.set(id, next);
    if (display) memoryFiles.set(id, { ...files, display });
    return next;
  }
  const transaction = db.transaction([PHOTOS, FILES], "readwrite");
  const photos = transaction.objectStore(PHOTOS);
  const stored = await request<StoredQueuedPhoto | undefined>(() => photos.get(id));
  const current = stored ? normalize(stored) : null;
  const changed = current ? change(current) : null;
  const next = changed ?? current;
  if (changed) {
    photos.put(next);
    if (display) {
      const files = transaction.objectStore(FILES);
      const stored = await request<PhotoFiles | undefined>(() => files.get(id));
      if (stored) files.put({ ...stored, display });
    }
  }
  await done(transaction);
  return next;
}

export async function getPhotoFiles(id: string): Promise<PhotoFiles | null> {
  const db = await open();
  if (db === null) return memoryFiles.get(id) ?? null;
  const files = await request<PhotoFiles | undefined>(() =>
    db.transaction(FILES, "readonly").objectStore(FILES).get(id),
  );
  return files ?? null;
}

export async function deleteQueuedPhoto(id: string): Promise<void> {
  const db = await open();
  if (db === null) {
    memoryPhotos.delete(id);
    memoryFiles.delete(id);
    return;
  }
  const transaction = db.transaction([PHOTOS, FILES], "readwrite");
  transaction.objectStore(PHOTOS).delete(id);
  transaction.objectStore(FILES).delete(id);
  await done(transaction);
}

/** その人の置いた写真(軽い方)。gameKey を渡せばそのゲームの分だけ。撮った順 */
export async function listQueuedPhotos(sub: string, gameKey: string | null = null): Promise<QueuedPhoto[]> {
  const db = await open();
  const all =
    db === null
      ? [...memoryPhotos.values()]
      : await request<StoredQueuedPhoto[]>(() => db.transaction(PHOTOS, "readonly").objectStore(PHOTOS).getAll());
  return all
    .map(normalize)
    .filter((photo) => photo.sub === sub && (gameKey === null || photo.gameKey === gameKey))
    .sort((a, b) => a.takenAt.localeCompare(b.takenAt));
}

const SUPPORTED_TYPES: ReadonlyArray<PhotoContentType> = ["image/jpeg", "image/png", "image/webp"];

/**
 * 撮った写真を、API が受ける形式にする。HEIC などは JPEG に描き直す(画素は縮めない)。
 * 描き直せなければ null
 */
export async function toUploadable(
  file: Blob,
): Promise<{ blob: Blob; contentType: PhotoContentType } | null> {
  const type = SUPPORTED_TYPES.find((supported) => supported === file.type);
  if (type) return { blob: file, contentType: type };
  try {
    const bitmap = await createImageBitmap(file);
    const canvas = document.createElement("canvas");
    canvas.width = bitmap.width;
    canvas.height = bitmap.height;
    canvas.getContext("2d")?.drawImage(bitmap, 0, 0);
    bitmap.close();
    const blob = await new Promise<Blob | null>((resolve) =>
      canvas.toBlob(resolve, "image/jpeg", 0.92),
    );
    return blob ? { blob, contentType: "image/jpeg" } : null;
  } catch {
    return null;
  }
}

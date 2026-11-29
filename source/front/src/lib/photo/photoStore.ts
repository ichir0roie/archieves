/**
 * 写真モードで撮った写真を、送り終えるまで端末(IndexedDB)に置く。
 *
 * 撮ったらまずここに置き、端末で処理した結果と画像も一緒に置く。送るのはゲームを終了したあと
 * (photoUploader.ts)で、送って結果を書けたら消す。localStorage は数 MB で写真が入らないので使わない。
 *
 * 置き場は二つに分ける。記入画面はエンドを行き来するたびに写真を読むので、そこで読み書きするのは
 * 軽い方(結果と荒い画像。QueuedPhoto)だけにし、重い方(元の写真と表示の画像。PhotoFiles)は
 * 処理するとき・的を合わせるとき・送るときにだけ読む。
 * IndexedDB を開けない(プライベートブラウズなど)ときは、画面を開いている間だけメモリに置く。
 */

/**
 * 送る写真の大きさの上限(app/core/photos.py の PHOTO_MAX_BYTES と揃える)。超える写真は API が
 * 受け付けで弾き、送り直しても通らないので、撮ったときに断る
 */
export const PHOTO_MAX_BYTES = 30 * 1024 * 1024;

/** 送る写真の形式。API が受けるもの(app/core/photos.py の PHOTO_EXTENSIONS) */
export type PhotoContentType = "image/jpeg" | "image/png" | "image/webp";

import type { ArrowColor } from "@/lib/api/schemas";
import type { PhotoAnalysisResult } from "./photoAnalysis";

/** 端末で処理した結果(画像は分けて置く) */
export type QueuedAnalysis = Omit<PhotoAnalysisResult, "display" | "preview">;

/** 置いた写真の、軽い方。記入画面がエンドを行き来するたびに読む */
export interface QueuedPhoto {
  id: string;
  /** 撮った人(ログインの sub) */
  sub: string;
  /** どのゲームの写真か(ScoreManager.photoQueueKey) */
  gameKey: string;
  /** 撮ったエンドの位置 */
  roundIndex: number;
  endIndex: number;
  /** 撮ったエンドの id。ゲームを終了して保存したときに付け、付いた写真から送る。終了するまでは null */
  endId: number | null;
  contentType: PhotoContentType;
  /** 元の写真の大きさ(バイト)。送るときに受け付けてもらう */
  size: number;
  takenAt: string;
  /** 同じ的に刺さったほかの人の矢と見分ける、ゲームの矢の色。終了したあとに処理し直すときにも使う */
  nockColor: string | null;
  fletchColor: ArrowColor | null;
  /** 端末で処理した結果。処理を終えるまでは null(画面を閉じて止まったら、開き直したときに処理し直す) */
  analysis: QueuedAnalysis | null;
  /** 記入画面で出す荒い画像。処理を終えるまでは null */
  preview: Blob | null;
  /** 処理し直した(的を手で合わせ直した)回数。送っている途中に処理し直したら、結果を書き直す */
  revision: number;
  /** 写真を読めなかった(撮り直してもらう)。送らない */
  unreadable: boolean;
  /** 元の写真・表示の画像を置き場へ送り終えた写真の id と、表示の画像のキー。結果を書き損ねたら、送り直さずに書き直す */
  uploadedPhotoId: number | null;
  displayKey: string | null;
}

/** 置いた写真の、重い方。処理するとき・的を合わせるとき・送るときにだけ読む */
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

/** バージョン 1 の形(一つの行に元の写真と表示の画像を持っていた) */
type QueuedPhotoV1 = Omit<QueuedPhoto, "endId" | "size" | "nockColor" | "fletchColor" | "preview" | "revision"> & {
  blob: Blob;
  display: Blob | null;
};

function open(): Promise<IDBDatabase | null> {
  opening ??= new Promise((resolve) => {
    try {
      const request = indexedDB.open(DB_NAME, 2);
      request.onupgradeneeded = (event) => {
        const db = request.result;
        if (event.oldVersion < 1) db.createObjectStore(PHOTOS, { keyPath: "id" });
        if (event.oldVersion < 2) {
          db.createObjectStore(FILES, { keyPath: "id" });
          if (event.oldVersion >= 1) migrateFromV1(request.transaction);
        }
      };
      request.onsuccess = () => resolve(request.result);
      request.onerror = () => resolve(null);
    } catch {
      resolve(null);
    }
  });
  return opening;
}

/** バージョン 1 で置いた写真を、軽い方と重い方に分け直す。荒い画像は無いので、表示の画像で代える */
function migrateFromV1(transaction: IDBTransaction | null) {
  if (!transaction) return;
  const photos = transaction.objectStore(PHOTOS);
  const files = transaction.objectStore(FILES);
  photos.openCursor().onsuccess = (event) => {
    const cursor = (event.target as IDBRequest<IDBCursorWithValue | null>).result;
    if (!cursor) return;
    const { blob, display, ...rest } = cursor.value as QueuedPhotoV1;
    files.put({ id: rest.id, original: blob, display } satisfies PhotoFiles);
    cursor.update({
      ...rest,
      endId: null,
      size: blob.size,
      nockColor: null,
      fletchColor: null,
      preview: display,
      revision: 0,
    } satisfies QueuedPhoto);
    cursor.continue();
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

/** 撮った写真を置く。軽い方と重い方を一緒に書く */
export async function addQueuedPhoto(photo: QueuedPhoto, files: PhotoFiles): Promise<void> {
  const db = await open();
  if (db === null) {
    memoryPhotos.set(photo.id, photo);
    memoryFiles.set(files.id, files);
    return;
  }
  const transaction = db.transaction([PHOTOS, FILES], "readwrite");
  transaction.objectStore(PHOTOS).put(photo);
  transaction.objectStore(FILES).put(files);
  await done(transaction);
}

/**
 * 軽い方を書き換える。読んでから書くまでを一つのトランザクションにし、記入画面と送り係が同じ写真を
 * 書き換えても、片方の書き換えを消さない。写真が消えていれば何もせず null
 */
export async function updateQueuedPhoto(
  id: string,
  change: (photo: QueuedPhoto) => QueuedPhoto,
): Promise<QueuedPhoto | null> {
  const db = await open();
  if (db === null) {
    const current = memoryPhotos.get(id);
    if (!current) return null;
    const next = change(current);
    memoryPhotos.set(id, next);
    return next;
  }
  const transaction = db.transaction(PHOTOS, "readwrite");
  const store = transaction.objectStore(PHOTOS);
  const current = await request<QueuedPhoto | undefined>(() => store.get(id));
  const next = current ? change(current) : null;
  if (next) store.put(next);
  await done(transaction);
  return next;
}

/** 重い方を書き換える(処理で作った表示の画像を置く)。写真が消えていれば何もしない */
export async function updatePhotoFiles(id: string, change: (files: PhotoFiles) => PhotoFiles): Promise<void> {
  const db = await open();
  if (db === null) {
    const current = memoryFiles.get(id);
    if (current) memoryFiles.set(id, change(current));
    return;
  }
  const transaction = db.transaction(FILES, "readwrite");
  const store = transaction.objectStore(FILES);
  const current = await request<PhotoFiles | undefined>(() => store.get(id));
  if (current) store.put(change(current));
  await done(transaction);
}

export async function getQueuedPhoto(id: string): Promise<QueuedPhoto | null> {
  const db = await open();
  if (db === null) return memoryPhotos.get(id) ?? null;
  const photo = await request<QueuedPhoto | undefined>(() => db.transaction(PHOTOS, "readonly").objectStore(PHOTOS).get(id));
  return photo ?? null;
}

export async function getPhotoFiles(id: string): Promise<PhotoFiles | null> {
  const db = await open();
  if (db === null) return memoryFiles.get(id) ?? null;
  const files = await request<PhotoFiles | undefined>(() => db.transaction(FILES, "readonly").objectStore(FILES).get(id));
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
      : await request<QueuedPhoto[]>(() => db.transaction(PHOTOS, "readonly").objectStore(PHOTOS).getAll());
  return all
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

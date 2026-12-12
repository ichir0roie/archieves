/**
 * 的の上で押したときの操作の決まり。的を押して入れるモードと写真モードで同じ決まりを使う
 * (モードごとに分けない)。
 *
 * - エンドが満ちるまでは、押すと新しい矢を入れる。矢がまとまっても、すぐ横に重ねて入れられるように
 * - エンドが満ちたら、押した近くの矢を掴む。動かして離せば動かし、動かさずに離せば(タップ)外す。
 *   外した矢は「1矢進む」で戻せる
 * - 矢の枠(EndView)を押して外すのも、モードに依らずいつでもできる
 */

/**
 * 掴んだ矢を、指がこれより動かずに離したら(px)、タップとみなして外す
 */
export const TAP_SLOP_PX = 6;

export type PressStart =
  /** 新しい矢を入れる */
  | { kind: "add" }
  /** index 番目の矢を掴む */
  | { kind: "grab"; index: number }
  /** 何もしない */
  | { kind: "none" };

/**
 * 押し始めの操作。nearest は押した所の近くの矢の番号(掴める距離に無ければ null)
 */
export function pressStart(args: { isEndFull: boolean; locked: boolean; nearest: number | null }): PressStart {
  if (args.isEndFull) return args.nearest === null ? { kind: "none" } : { kind: "grab", index: args.nearest };
  if (args.locked) return { kind: "none" };
  return { kind: "add" };
}

/** 掴んだ矢を離したときの操作。fingerMovedPx は押した所から離した所までの指の動き */
export function grabRelease(fingerMovedPx: number): "move" | "remove" {
  return fingerMovedPx < TAP_SLOP_PX ? "remove" : "move";
}

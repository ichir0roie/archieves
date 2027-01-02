import type { SightMarkRead } from "@/lib/api";
import { BOW_TYPES } from "./scoreConfig";

/** 欄の長さ。バックエンドの app/core/sight_marks.py と揃える */
export const SIGHT_MARK_VALUE_MAX_LENGTH = 30;
export const SIGHT_MARK_NOTE_MAX_LENGTH = 200;

/** 照準の目盛り帳の画面。ゲーム設定の照準の行と、設定の画面から開く */
export const SIGHT_MARKS_PATH = "/sight-marks";

/** その弓・距離の今の値(いちばん新しい日のもの)。無ければ null。marks は API の並び(新しい日が先) */
export function latestSightMark(
  marks: ReadonlyArray<SightMarkRead>,
  bowType: string,
  distanceM: number,
): SightMarkRead | null {
  return marks.find((mark) => mark.bow_type === bowType && mark.distance_m === distanceM) ?? null;
}

export type SightMarkDistance = {
  distanceM: number;
  latest: SightMarkRead;
  /** 前の値。新しい日が先 */
  older: Array<SightMarkRead>;
};

export type SightMarkBow = {
  bowType: string;
  distances: Array<SightMarkDistance>;
};

/** 目盛り帳を、弓の種類(設定の画面と同じ順。自由入力の弓は後ろ)→ 距離(近い順)にまとめる */
export function groupSightMarks(marks: ReadonlyArray<SightMarkRead>): Array<SightMarkBow> {
  const byBow = new Map<string, Map<number, Array<SightMarkRead>>>();
  for (const mark of marks) {
    const distances = byBow.get(mark.bow_type) ?? new Map<number, Array<SightMarkRead>>();
    byBow.set(mark.bow_type, distances);
    distances.set(mark.distance_m, [...(distances.get(mark.distance_m) ?? []), mark]);
  }
  const order = (bowType: string) => {
    const index = BOW_TYPES.findIndex((bow) => bow.id === bowType);
    return index === -1 ? BOW_TYPES.length : index;
  };
  return [...byBow.entries()]
    .sort(([a], [b]) => order(a) - order(b) || a.localeCompare(b))
    .map(([bowType, distances]) => ({
      bowType,
      distances: [...distances.entries()]
        .sort(([a], [b]) => a - b)
        .map(([distanceM, [latest, ...older]]) => ({ distanceM, latest, older })),
    }));
}

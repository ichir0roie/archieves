import type { PracticeGoalRead, SightMarkRead, TodayMenuStateRead } from "@/lib/api/schemas";
import {
  currentNockColor,
  currentTargetTypeId,
  DEFAULT_AIM_SETTINGS,
  DEFAULT_ROUND_SETUP,
  isValidAimSettings,
  isValidRoundSetup,
  selectableTargetTypeId,
  type AimSettings,
  type InputMode,
  type RoundSetup,
} from "@/lib/score/scoreConfig";
import { NO_CONDITIONS } from "@/lib/score/conditions";
import {
  SCORE_SHEET_CACHE_VERSION,
  type PhotoPhase,
  type ScoreSheetCache,
  type Sheet,
  type SheetEnd,
  type SheetRound,
} from "@/lib/score/scoreSheetCache";

const ROUND_SETUP_KEY = "roundSetup";

/**
 * The distance/target size/arrows per end/end count/round count chosen on the setup screen.
 * 天気と風は日ごとに変わるので残さない(前の日の天気のまま、気づかずに記録しないように)。場所と屋内外は残す
 */
export function saveRoundSetup(setup: RoundSetup) {
  const kept: RoundSetup = { ...setup, ...NO_CONDITIONS, venue: setup.venue };
  localStorage.setItem(ROUND_SETUP_KEY, JSON.stringify(kept));
}

/**
 * Anything stored under this key is user-editable and can predate a change
 * to RoundSetup's shape, so a stored setup that no longer describes a
 * scorable game is treated as absent rather than fed to ScoreManager.
 */
export function loadRoundSetup(): RoundSetup | null {
  const raw = localStorage.getItem(ROUND_SETUP_KEY);
  if (!raw) return null;
  try {
    const setup = { ...DEFAULT_ROUND_SETUP, ...(JSON.parse(raw) as Partial<RoundSetup>) };
    // 的のプリセットを変えた。前に選んだ的が選べなくなっても、ほかの設定は残す
    setup.targetType = selectableTargetTypeId(String(setup.targetType));
    // ノックの色を名前で選んでいたころの設定は、測った色の形に直す
    setup.nockColor = currentNockColor(setup.nockColor);
    return isValidRoundSetup(setup) ? setup : null;
  } catch {
    return null;
  }
}

const SCORE_LOG_COLLAPSED_KEY = "scoreLogCollapsed";

/** スコアで閉じている見出しのキー(年・月・日)。localStorage が使えなければ全部開いた扱い */
export function loadScoreLogCollapsed(): Array<string> {
  try {
    const parsed: unknown = JSON.parse(localStorage.getItem(SCORE_LOG_COLLAPSED_KEY) ?? "[]");
    return Array.isArray(parsed) ? parsed.filter((key) => typeof key === "string") : [];
  } catch {
    return [];
  }
}

export function saveScoreLogCollapsed(keys: Array<string>) {
  try {
    localStorage.setItem(SCORE_LOG_COLLAPSED_KEY, JSON.stringify(keys));
  } catch {
    // 保存できなくても、開閉そのものは画面の中で動く
  }
}

const DIARY_LOG_COLLAPSED_KEY = "diaryLogCollapsed";

/** 日記一覧で閉じている月のキー。localStorage が使えなければ全部開いた扱い */
export function loadDiaryLogCollapsed(): Array<string> {
  try {
    const parsed: unknown = JSON.parse(localStorage.getItem(DIARY_LOG_COLLAPSED_KEY) ?? "[]");
    return Array.isArray(parsed) ? parsed.filter((key) => typeof key === "string") : [];
  } catch {
    return [];
  }
}

export function saveDiaryLogCollapsed(keys: Array<string>) {
  try {
    localStorage.setItem(DIARY_LOG_COLLAPSED_KEY, JSON.stringify(keys));
  } catch {
    // 保存できなくても、開閉そのものは画面の中で動く
  }
}

/** 書きかけの日記(app/diary/page.tsx)。同じ端末の別の人に見せないよう、sub ごとに分ける */
function diaryDraftKey(sub: string) {
  return `diaryDraft:${sub}`;
}

export function loadDiaryDraft(sub: string): string {
  try {
    return localStorage.getItem(diaryDraftKey(sub)) ?? "";
  } catch {
    return "";
  }
}

/** 空なら消す */
export function saveDiaryDraft(sub: string, body: string) {
  try {
    if (body === "") localStorage.removeItem(diaryDraftKey(sub));
    else localStorage.setItem(diaryDraftKey(sub), body);
  } catch {
    // 控えを残せなくても、画面の中の文はある
  }
}

const APP_USER_KEY = "appUser";
const APP_USER_EVENT = "archieves:app-user";

/** API の利用者(`/users/me`)のうち、画面を開くたびに読み直さずに済ませたいもの */
export interface CachedAppUser {
  sub: string;
  id: number;
  name: string;
  isAdmin: boolean;
}

/** 別の人がログインし直したときに前の人の値を使わないよう、今のログインの sub と合うときだけ返す */
export function loadCachedAppUser(sub: string): CachedAppUser | null {
  try {
    const parsed: unknown = JSON.parse(localStorage.getItem(APP_USER_KEY) ?? "null");
    if (typeof parsed !== "object" || parsed === null) return null;
    const user = parsed as Partial<CachedAppUser>;
    if (
      user.sub !== sub ||
      typeof user.id !== "number" ||
      typeof user.name !== "string" ||
      typeof user.isAdmin !== "boolean"
    ) {
      return null;
    }
    return {
      sub: user.sub,
      id: user.id,
      name: user.name,
      isAdmin: user.isAdmin,
    };
  } catch {
    return null;
  }
}

/** 書いたら、開いたままのメニュー(Nav)などが読み直せるよう知らせる */
export function saveCachedAppUser(user: CachedAppUser) {
  try {
    localStorage.setItem(APP_USER_KEY, JSON.stringify(user));
  } catch {
    // 保存できなければ、次に要るときに API から読む
  }
  window.dispatchEvent(new Event(APP_USER_EVENT));
}

/** 消したときだけ知らせる。無いのに知らせると、知らせを受けて登録を確かめ直す AuthGate が、登録の前の人で
 * 「確かめる → 404 で消す → 知らせる」を繰り返す */
export function clearCachedAppUser() {
  try {
    if (localStorage.getItem(APP_USER_KEY) === null) return;
    localStorage.removeItem(APP_USER_KEY);
  } catch {
    // 消せなくても、sub が違えば使われない
    return;
  }
  window.dispatchEvent(new Event(APP_USER_EVENT));
}

export function subscribeCachedAppUser(onChange: () => void): () => void {
  window.addEventListener(APP_USER_EVENT, onChange);
  // 別のタブでの書き換え
  window.addEventListener("storage", onChange);
  return () => {
    window.removeEventListener(APP_USER_EVENT, onChange);
    window.removeEventListener("storage", onChange);
  };
}

/** 照準の目盛り帳の控え(hooks/useSightMarks.ts)。同じ端末の別の人の値を出さないよう、sub ごとに分ける */
function sightMarksKey(sub: string) {
  return `sightMarks:${sub}`;
}

export function loadSightMarksCache(sub: string): Array<SightMarkRead> {
  try {
    const parsed: unknown = JSON.parse(localStorage.getItem(sightMarksKey(sub)) ?? "[]");
    return Array.isArray(parsed) ? (parsed as Array<SightMarkRead>) : [];
  } catch {
    return [];
  }
}

export function saveSightMarksCache(sub: string, marks: Array<SightMarkRead>) {
  try {
    if (marks.length === 0) localStorage.removeItem(sightMarksKey(sub));
    else localStorage.setItem(sightMarksKey(sub), JSON.stringify(marks));
  } catch {
    // 保存できなければ、設定の画面に前回の値が出ないだけ
  }
}

/** ホームに出す練習の目標の控え(hooks/usePracticeGoal.ts)。sub ごとに分ける */
function practiceGoalKey(sub: string) {
  return `practiceGoal:${sub}`;
}

export function loadPracticeGoalCache(sub: string): PracticeGoalRead | null {
  try {
    const parsed = JSON.parse(
      localStorage.getItem(practiceGoalKey(sub)) ?? "null",
    ) as Partial<PracticeGoalRead> | null;
    // 形が変わる前の控えは無いものとして扱う
    return parsed?.week && parsed.month ? (parsed as PracticeGoalRead) : null;
  } catch {
    return null;
  }
}

/** 目標をやめていれば控えを消し、ホームで何も読まないようにする */
export function savePracticeGoalCache(sub: string, goal: PracticeGoalRead | null) {
  try {
    if (goal === null || goal.weekly_arrows === null) localStorage.removeItem(practiceGoalKey(sub));
    else localStorage.setItem(practiceGoalKey(sub), JSON.stringify(goal));
  } catch {
    // 保存できなければ、ホームに目標が出ないだけ
  }
}

/** ホームに出す今日のメニューの控え(hooks/useTodayMenu.ts)。sub ごとに分ける */
function todayMenuKey(sub: string) {
  return `todayMenu:${sub}`;
}

export function loadTodayMenuCache(sub: string): TodayMenuStateRead | null {
  try {
    const parsed = JSON.parse(
      localStorage.getItem(todayMenuKey(sub)) ?? "null",
    ) as Partial<TodayMenuStateRead> | null;
    return parsed?.menu_date ? (parsed as TodayMenuStateRead) : null;
  } catch {
    return null;
  }
}

/** 書いてあるか書いている間だけ残す。どちらでもなければ控えを消す */
export function saveTodayMenuCache(sub: string, state: TodayMenuStateRead) {
  const writing = state.status === "pending" || state.status === "running";
  try {
    if (state.menu === null && !writing) localStorage.removeItem(todayMenuKey(sub));
    else localStorage.setItem(todayMenuKey(sub), JSON.stringify(state));
  } catch {
    // 保存できなければ、ホームを開いたときに読み終わるまで出ないだけ
  }
}

const INPUT_MODE_KEY = "inputMode";
/** 入れ方に写真を足す前の、点だけ入力かどうかのキー。残っていれば、点だけ入力の既定に使う */
const NUMBER_PAD_KEY = "numberPadInput";

/** 前回のゲームを始めた入れ方。設定の画面の既定にする */
export function saveLastInputMode(mode: InputMode) {
  try {
    localStorage.setItem(INPUT_MODE_KEY, mode);
    localStorage.removeItem(NUMBER_PAD_KEY);
  } catch {
    // 保存できなければ、次は的で入れる既定になるだけ
  }
}

export function loadLastInputMode(): InputMode {
  try {
    const saved = localStorage.getItem(INPUT_MODE_KEY);
    if (saved === "target" || saved === "numberPad" || saved === "photo") return saved;
    return JSON.parse(localStorage.getItem(NUMBER_PAD_KEY) ?? "false") === true ? "numberPad" : "target";
  } catch {
    return "target";
  }
}

const AIM_SETTINGS_KEY = "aimSettings";

export function saveAimSettings(settings: AimSettings) {
  try {
    localStorage.setItem(AIM_SETTINGS_KEY, JSON.stringify(settings));
  } catch {
    // 保存できなければ、記入画面は既定の倍率・感度で動く
  }
}

/** 記入画面のズームの倍率と感度。保存が無い・壊れていれば既定の値 */
export function loadAimSettings(): AimSettings {
  try {
    const raw = localStorage.getItem(AIM_SETTINGS_KEY);
    if (!raw) return DEFAULT_AIM_SETTINGS;
    const settings = { ...DEFAULT_AIM_SETTINGS, ...(JSON.parse(raw) as Partial<AimSettings>) };
    return isValidAimSettings(settings) ? settings : DEFAULT_AIM_SETTINGS;
  } catch {
    return DEFAULT_AIM_SETTINGS;
  }
}

const TARGET_DIAMETER_KEY = "targetDiameterPx";

/** 記入画面で最後に描いた的の直径(px)。設定画面が矢の太さ(mm)を px に直して見本を描くのに使う */
export function saveTargetDiameterPx(diameterPx: number) {
  if (diameterPx <= 0) return;
  try {
    localStorage.setItem(TARGET_DIAMETER_KEY, String(diameterPx));
  } catch {
    // 保存できなければ、設定画面は画面の幅から見積もる
  }
}

export function loadTargetDiameterPx(): number | null {
  try {
    const value = Number(localStorage.getItem(TARGET_DIAMETER_KEY));
    return Number.isFinite(value) && value > 0 ? value : null;
  } catch {
    return null;
  }
}

/**
 * 入力の途中のゲームは利用者ごとのキーに置く。同じ端末で別の人がログインして始めても、前の人の
 * 保存していない記録を上書きしない
 */
function scoreSheetKey(sub: string) {
  return `scoreSheet:${sub}`;
}

/** 利用者ごとのキーに分ける前のキー。残っていれば、続きを失わないよう今の利用者のものとして読む */
const LEGACY_SCORE_SHEET_KEY = "scoreSheet";

/** localStorage に残っているかもしれない、古い形も含めたキャッシュ */
type StoredScoreSheetCache = Omit<ScoreSheetCache, "sub" | "sheet" | "numberPad" | "photoPhase"> & {
  /** 点だけ入力を足す前のキャッシュには無い(的で入れていたもの) */
  numberPad?: boolean;
  /** 写真モードを足す前のキャッシュには無い */
  photoPhase?: PhotoPhase | null;
  sheet: Omit<Sheet, "arrow_diameter_mm" | "all_in" | "backfilled" | "rounds" | "nock_color" | "fletch_color" | "place" | "venue" | "weather" | "wind_speed" | "wind_direction"> & {
    /** 矢の色を足す前のキャッシュには無い */
    nock_color?: Sheet["nock_color"];
    fletch_color?: Sheet["fletch_color"];
    /** 場所を足す前のキャッシュには無い */
    place?: Sheet["place"];
    /** 屋内外・天気・風を足す前のキャッシュには無い */
    venue?: Sheet["venue"];
    weather?: Sheet["weather"];
    wind_speed?: Sheet["wind_speed"];
    wind_direction?: Sheet["wind_direction"];
    rounds: Array<
      Omit<SheetRound, "ends"> & {
        /** 写真モードを足す前のキャッシュには、写真の印が無い */
        ends: Array<Omit<SheetEnd, "has_photo" | "estimates_applied"> & Partial<SheetEnd>>;
      }
    >;
    /** 矢の直径を px で持っていたころのキャッシュには無い */
    arrow_diameter_mm?: number | null;
    /** 矢の直径を px で持っていたころの欄。的の大きさが分からず mm に直せないので捨て、既定の太さにする */
    arrow_diameter_px?: number | null;
    /** インサイドアウトを足す前のキャッシュには無い */
    all_in?: boolean;
    /** あとから入力を足す前のキャッシュには無い */
    backfilled?: boolean;
  };
};

function readStoredScoreSheetCache(key: string): StoredScoreSheetCache | null {
  try {
    const parsed = JSON.parse(localStorage.getItem(key) ?? "null") as StoredScoreSheetCache | null;
    if (
      !parsed ||
      parsed.version !== SCORE_SHEET_CACHE_VERSION ||
      !Array.isArray(parsed.sheet?.rounds)
    ) {
      return null;
    }
    return parsed;
  } catch {
    return null;
  }
}

/** sub の人の入力の途中のゲーム(lib/score/scoreSheetCache.ts)。古い形は今の形に移して返す */
export function loadScoreSheetCache(sub: string): ScoreSheetCache | null {
  const stored =
    readStoredScoreSheetCache(scoreSheetKey(sub)) ??
    readStoredScoreSheetCache(LEGACY_SCORE_SHEET_KEY);
  if (!stored) return null;
  const { arrow_diameter_px: _, ...sheet } = stored.sheet;
  return {
    ...stored,
    sub,
    numberPad: stored.numberPad ?? false,
    photoPhase: stored.photoPhase ?? null,
    sheet: {
      ...sheet,
      arrow_diameter_mm: sheet.arrow_diameter_mm ?? null,
      all_in: sheet.all_in ?? false,
      // ノックの色を名前で選んでいたころのキャッシュは、db と同じ測った色の形に直す
      nock_color: currentNockColor(sheet.nock_color),
      fletch_color: sheet.fletch_color ?? null,
      place: sheet.place ?? null,
      venue: sheet.venue ?? null,
      weather: sheet.weather ?? null,
      wind_speed: sheet.wind_speed ?? null,
      wind_direction: sheet.wind_direction ?? null,
      backfilled: sheet.backfilled ?? false,
      match_id: sheet.match_id ?? null,
      revision: sheet.revision ?? null,
      // db の的の名前はマイグレーションで変えたので、送ると変えたとみなされて弾かれないよう合わせる
      rounds: sheet.rounds.map((round) => ({
        ...round,
        target_type: currentTargetTypeId(round.target_type),
        ends: round.ends.map((end) => ({
          ...end,
          has_photo: end.has_photo ?? false,
          estimates_applied: end.estimates_applied ?? false,
        })),
      })),
    },
    setup: stored.setup && {
      ...stored.setup,
      targetType: selectableTargetTypeId(stored.setup.targetType),
    },
  };
}

export function saveScoreSheetCache({ sub, ...cache }: Omit<ScoreSheetCache, "version">) {
  try {
    localStorage.setItem(
      scoreSheetKey(sub),
      JSON.stringify({ ...cache, version: SCORE_SHEET_CACHE_VERSION }),
    );
    localStorage.removeItem(LEGACY_SCORE_SHEET_KEY);
  } catch {
    // 書けなくても(容量切れなど)画面の中の記録はあり、保存・終了で API に送れる
  }
}

export function clearScoreSheetCache(sub: string) {
  try {
    localStorage.removeItem(scoreSheetKey(sub));
    localStorage.removeItem(LEGACY_SCORE_SHEET_KEY);
  } catch {
    // 消せなくても、次に始めるときに上書きする
  }
}

import type { Venue, Weather, WindDirection, WindSpeed } from "@/lib/api";
import type { Texts } from "@/lib/text";

/** ゲームをした時の屋内外・天気・風。選ばなければ null。選択肢は並べる順(API の app/core/conditions.py と揃える) */
export interface GameConditions {
  venue: Venue | null;
  weather: Weather | null;
  windSpeed: WindSpeed | null;
  /** 的に向かう射手から見た、風の来る方 */
  windDirection: WindDirection | null;
}

export const VENUES: ReadonlyArray<Venue> = ["outdoor", "indoor"];
export const WEATHERS: ReadonlyArray<Weather> = ["sunny", "cloudy", "rain", "snow"];
export const WIND_SPEEDS: ReadonlyArray<WindSpeed> = ["calm", "light", "moderate", "strong"];
export const WIND_DIRECTIONS: ReadonlyArray<WindDirection> = ["head", "tail", "left", "right", "shifting"];

export const NO_CONDITIONS: GameConditions = {
  venue: null,
  weather: null,
  windSpeed: null,
  windDirection: null,
};

function isOneOf(options: ReadonlyArray<string>, value: unknown): boolean {
  return value === null || options.includes(value as string);
}

export function isValidConditions(conditions: GameConditions): boolean {
  return (
    isOneOf(VENUES, conditions.venue) &&
    isOneOf(WEATHERS, conditions.weather) &&
    isOneOf(WIND_SPEEDS, conditions.windSpeed) &&
    isOneOf(WIND_DIRECTIONS, conditions.windDirection)
  );
}

/** 選び直したことで意味を失う欄を消す。屋内なら天気と風、無風なら風の向き */
export function withoutMeaningless(conditions: GameConditions): GameConditions {
  if (conditions.venue === "indoor") return { ...NO_CONDITIONS, venue: "indoor" };
  if (conditions.windSpeed === "calm") return { ...conditions, windDirection: null };
  return conditions;
}

/** 風の一言。強さと向きのどちらかだけでも出す。どちらも無ければ null */
export function windText(
  T: Texts,
  { windSpeed, windDirection }: Pick<GameConditions, "windSpeed" | "windDirection">,
): string | null {
  const speed = windSpeed === null ? null : T.options.windSpeed[windSpeed];
  const direction = windDirection === null ? null : T.options.windDirection[windDirection];
  if (speed !== null && direction !== null) return T.game.windValue(speed, direction);
  return speed ?? direction;
}

"use client";

import { useState } from "react";
import ApiErrorAlert from "@/components/ApiErrorAlert";
import { useLoad } from "@/hooks/useLoad";
import BackButton from "@/components/BackButton";
import PageHeader from "@/components/PageHeader";
import MonthRangeFilter from "@/components/MonthRangeFilter";
import StatSummaryCard from "@/components/StatSummaryCard";
import ScoreTrendChart, { type TrendPoint } from "@/components/ScoreTrendChart";
import Field from "@/components/Field";
import Picker, { type PickerOption } from "@/components/Picker";
import Segment from "@/components/Segment";
import {
  RangePreset,
  presetRange,
  toIsoMonthBound,
} from "@/lib/monthRange";
import { VENUES, WEATHERS, WIND_DIRECTIONS, WIND_SPEEDS } from "@/lib/score/conditions";
import { useT } from "@/lib/text";
import {
  EndScoreSummary,
  GameKindOptions,
  ScoreStatistics,
  RoundScoreSummary,
  StatisticsQuery,
  getEndScoreStatistics,
  getGameKindOptions,
  getPointScoreStatistics,
  getRoundScoreStatistics,
  listEndScores,
  listRoundScores,
} from "@/lib/api";

type DashboardData = {
  roundStats: ScoreStatistics;
  endStats: ScoreStatistics;
  pointStats: ScoreStatistics;
  rounds: RoundScoreSummary[];
  ends: EndScoreSummary[];
};

type Axis = "round" | "end" | "point";

type KindKey = "bowType" | "distance" | "targetType" | "endSize" | "roundSize" | "gameSize";

type ConditionKey = "place" | "venue" | "weather" | "windSpeed" | "windDirection";

type FilterKey = KindKey | ConditionKey;

/** 種別の絞り込み。"" はすべて */
type Kind = Record<FilterKey, string>;

const ALL = "";

const KIND_KEYS: ReadonlyArray<KindKey> = [
  "bowType",
  "distance",
  "targetType",
  "endSize",
  "roundSize",
  "gameSize",
];

/** 場所・天気・風。数が多く、書いていない人には要らないので、閉じた欄にまとめる */
const CONDITION_KEYS: ReadonlyArray<ConditionKey> = [
  "place",
  "venue",
  "weather",
  "windSpeed",
  "windDirection",
];

const NO_KIND: Kind = {
  bowType: ALL,
  distance: ALL,
  targetType: ALL,
  endSize: ALL,
  roundSize: ALL,
  gameSize: ALL,
  place: ALL,
  venue: ALL,
  weather: ALL,
  windSpeed: ALL,
  windDirection: ALL,
};

/** 選択肢を、入力の画面と同じ並びで、記録にあるものだけにする */
function conditionOptions<V extends string>(
  order: ReadonlyArray<V>,
  recorded: ReadonlyArray<V>,
  labels: Record<V, string>,
): PickerOption[] {
  return order
    .filter((value) => recorded.includes(value))
    .map((value) => ({ value, label: labels[value] }));
}

function toNumber(value: string): number | undefined {
  return value === ALL ? undefined : Number(value);
}

function kindQuery(kind: Kind): StatisticsQuery {
  return {
    bowType: kind.bowType || undefined,
    distanceM: toNumber(kind.distance),
    targetType: kind.targetType || undefined,
    endSize: toNumber(kind.endSize),
    roundSize: toNumber(kind.roundSize),
    gameSize: toNumber(kind.gameSize),
    place: kind.place || undefined,
    // 選択肢は API が返した値だけなので、その型に戻す
    venue: (kind.venue || undefined) as StatisticsQuery["venue"],
    weather: (kind.weather || undefined) as StatisticsQuery["weather"],
    windSpeed: (kind.windSpeed || undefined) as StatisticsQuery["windSpeed"],
    windDirection: (kind.windDirection || undefined) as StatisticsQuery["windDirection"],
  };
}

/**
 * 日ごとの平均。ゲームごとの合計だとラウンド数・エンド数の違いで値が飛ぶので、
 * 1 ラウンド・1 エンド・1 本あたりに均して並べる。
 */
function dailyTrend(axis: Axis, rounds: RoundScoreSummary[], ends: EndScoreSummary[]): TrendPoint[] {
  const byDate = new Map<string, { sum: number; denominator: number; count: number }>();
  const add = (date: string, sum: number, denominator: number) => {
    const acc = byDate.get(date) ?? { sum: 0, denominator: 0, count: 0 };
    acc.sum += sum;
    acc.denominator += denominator;
    acc.count += 1;
    byDate.set(date, acc);
  };
  if (axis === "end") {
    ends.forEach((e) => add(e.recorded_at, e.total_score, 1));
  } else if (axis === "round") {
    rounds.forEach((r) => add(r.recorded_at, r.total_score, 1));
  } else {
    // 1 本平均は本数で重みを付ける(本数の少ないラウンドに引っ張られない)
    rounds.filter((r) => r.arrow_count > 0).forEach((r) => add(r.recorded_at, r.total_score, r.arrow_count));
  }
  return [...byDate.entries()]
    .sort(([a], [b]) => a.localeCompare(b))
    .map(([date, acc]) => ({
      date,
      value: acc.sum / acc.denominator,
      count: acc.count,
    }));
}

export default function Page() {
  const T = useT();
  const [startMonth, setStartMonth] = useState("");
  const [endMonth, setEndMonth] = useState("");
  const [appliedQuery, setAppliedQuery] = useState<StatisticsQuery>({});
  const [preset, setPreset] = useState<RangePreset | "custom">("all");
  const [axis, setAxis] = useState<Axis>("round");
  const [kind, setKind] = useState<Kind>(NO_KIND);
  const { data: kindOptions } = useLoad<GameKindOptions>(() => getGameKindOptions(), []);
  const { data, loading, error } = useLoad<DashboardData>(async () => {
    const query = {
      ...appliedQuery,
      ...kindQuery(kind),
    };
    const [roundStats, endStats, pointStats, rounds, ends] = await Promise.all([
      getRoundScoreStatistics(query),
      getEndScoreStatistics(query),
      getPointScoreStatistics(query),
      listRoundScores(query),
      listEndScores(query),
    ]);
    return { roundStats, endStats, pointStats, rounds, ends };
  }, [appliedQuery, kind]);

  const AXIS_OPTIONS = (["round", "end", "point"] as const).map((value) => ({
    value,
    label: T.stats.analysis.axisOption[value],
  }));

  function kindPickerOptions(key: FilterKey): PickerOption[] {
    if (!kindOptions) return [];
    switch (key) {
      case "bowType":
        return kindOptions.bow_types.map((v) => ({ value: v, label: T.options.bowType[v] ?? v }));
      case "distance":
        return kindOptions.distances_m.map((v) => ({ value: String(v), label: `${v}m` }));
      case "targetType":
        return kindOptions.target_types.map((v) => ({ value: v, label: T.options.targetType[v] ?? v }));
      case "endSize":
        return kindOptions.end_sizes.map((v) => ({ value: String(v), label: String(v) }));
      case "roundSize":
        return kindOptions.round_sizes.map((v) => ({ value: String(v), label: String(v) }));
      case "gameSize":
        return kindOptions.game_sizes.map((v) => ({ value: String(v), label: String(v) }));
      case "place":
        return kindOptions.places.map((v) => ({ value: v, label: v }));
      case "venue":
        return conditionOptions(VENUES, kindOptions.venues, T.options.venue);
      case "weather":
        return conditionOptions(WEATHERS, kindOptions.weathers, T.options.weather);
      case "windSpeed":
        return conditionOptions(WIND_SPEEDS, kindOptions.wind_speeds, T.options.windSpeed);
      case "windDirection":
        return conditionOptions(
          WIND_DIRECTIONS,
          kindOptions.wind_directions,
          T.options.windDirection,
        );
    }
  }

  function handlePreset(next: RangePreset) {
    setPreset(next);
    setStartMonth("");
    setEndMonth("");
    setAppliedQuery(presetRange(next));
  }

  function handleCustom() {
    setPreset("custom");
  }

  function handleApply() {
    setAppliedQuery({
      start: toIsoMonthBound(startMonth, "start"),
      end: toIsoMonthBound(endMonth, "end"),
    });
  }

  function handleReset() {
    setPreset("all");
    setStartMonth("");
    setEndMonth("");
    setAppliedQuery({});
  }

  const chosenConditions = CONDITION_KEYS.flatMap((key) =>
    kindPickerOptions(key).filter((option) => option.value === kind[key]).map((option) => option.label),
  );

  function renderFilter(key: FilterKey) {
    return (
      <Field
        key={key}
        label={T.stats.analysis.kind[key]}
      >
        {(id) => (
          <Picker
            id={id}
            title={T.stats.analysis.kind[key]}
            options={kindPickerOptions(key)}
            value={kind[key]}
            onChange={(value) => setKind((prev) => ({ ...prev, [key]: value }))}
            emptyLabel={T.all}
          />
        )}
      </Field>
    );
  }

  return (
    <div className="page wide">
      <PageHeader title={T.stats.analysis.title} />
      <div
        className="toolbar"
        role="group"
        aria-label={T.stats.analysis.presetLabel}
      >
        {(["year", "month", "all"] as const).map((key) => (
          <button
            key={key}
            type="button"
            className={preset === key ? "primary" : undefined}
            aria-pressed={preset === key}
            onClick={() => handlePreset(key)}
          >
            {T.stats.analysis.preset[key]}
          </button>
        ))}
        <button
          type="button"
          className={preset === "custom" ? "primary" : undefined}
          aria-pressed={preset === "custom"}
          onClick={handleCustom}
        >
          {T.stats.analysis.preset.custom}
        </button>
      </div>
      {preset === "custom" && (
        <MonthRangeFilter
          startMonth={startMonth}
          endMonth={endMonth}
          onStartMonthChange={setStartMonth}
          onEndMonthChange={setEndMonth}
          onApply={handleApply}
          onReset={handleReset}
        />
      )}

      <div className="toolbar">{KIND_KEYS.map(renderFilter)}</div>
      <details className="AnalysisConditions conditions">
        <summary>
          <span className="conditions-title">{T.stats.analysis.conditions}</span>
          <span className="conditions-value">
            {chosenConditions.length > 0 ? chosenConditions.join(T.game.conditionSeparator) : T.all}
          </span>
        </summary>
        <div className="stack">
          <span className="hint muted small">{T.stats.analysis.conditionsHint}</span>
          <div className="toolbar">{CONDITION_KEYS.map(renderFilter)}</div>
        </div>
      </details>

      {loading && <p className="status empty">{T.loading}</p>}

      {error && <ApiErrorAlert error={error} />}

      {!loading && !error && data && (
        <>
          <div className="cards">
            <StatSummaryCard
              title={T.stats.card.round}
              unit={T.unit.point}
              stats={data.roundStats}
            />
            <StatSummaryCard
              title={T.stats.card.end}
              unit={T.unit.point}
              stats={data.endStats}
            />
            <StatSummaryCard
              title={T.stats.card.point}
              unit={T.unit.point}
              stats={data.pointStats}
            />
          </div>

          <div className="field">
            <span className="field-label">{T.stats.analysis.axis}</span>
            <Segment
              options={AXIS_OPTIONS}
              value={axis}
              onChange={setAxis}
              label={T.stats.analysis.axis}
            />
          </div>
          <ScoreTrendChart
            points={dailyTrend(axis, data.rounds, data.ends)}
            axisLabel={T.stats.analysis.axisOption[axis]}
          />
        </>
      )}
      <BackButton />
    </div>
  );
}

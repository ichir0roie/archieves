import type { stats as ja } from "../ja/stats";
import { terms as t } from "./terms";

export const stats: typeof ja = {
  averageUnit: (unit: string) => `Avg ${unit}`,
  card: {
    round: "Total points per round",
    end: "Total points per end",
    point: "Points per arrow",
  },
  metric: {
    min: "Min",
    max: "Max",
    median: "Median",
    count: "Count",
  },
  chart: {
    empty: "No rounds to show",
    ariaLabel: (axis: string) => `Line chart of daily ${axis}`,
    pointTitle: (date: string, value: string, count: number, smoothed: string) =>
      `${date}\n${value}${t.unit.point} (average of ${count})\nTrend up to this day ${smoothed}${t.unit.point}`,
    legendDay: "Average of the day",
    legendSmoothed: (days: number) => `Average of the last ${days} days`,
  },
  filter: {
    startMonth: "Start month",
    endMonth: "End month",
    monthPlaceholder: "YYYY/MM",
  },
  analysis: {
    title: "Statistics dashboard",
    presetLabel: "Period presets",
    preset: {
      year: "Past year",
      month: "Past month",
      all: t.allPeriod,
      custom: "Custom",
    },
    axis: "Chart axis",
    axisOption: {
      round: "Average per round",
      end: "Average per end",
      point: "Average per arrow",
    },
    kind: {
      bowType: t.bowType,
      distance: t.distance,
      targetType: t.targetType,
      endSize: "Arrows per end",
      roundSize: "Ends per round",
      gameSize: "Rounds per game",
      place: t.place,
      venue: t.venue,
      weather: t.weather,
      windSpeed: t.windSpeed,
      windDirection: t.windDirection,
    },
    conditions: "Filter by place, weather and wind",
    conditionsHint: "Choosing one leaves only the games where it was recorded.",
    arrows: (count: number) => `(${count})`,
    distribution: {
      title: "Score breakdown",
      lead: "See whether you lose points to misses or to a run of 7s and 8s.",
      count: (count: number) => String(count),
      percent: (percent: number) => `${percent}%`,
    },
    groups: {
      title: "Arrow groups",
      lead: "Fix an off-center group with the sight, and a wide group with your form.",
      name: (bow: string | null, distanceM: number, target: string) =>
        [bow, `${distanceM}m`, target].filter(Boolean).join(", "),
      average: (average: string, count: number) => `Average ${average} (${count} arrows)`,
      mapLabel: "Target with the center and spread of the group",
      center: "Off center by",
      spread: "Spread",
      offset: (xCm: number, yCm: number) => {
        const parts = [
          Math.abs(xCm) >= 0.05 ? `${Math.abs(xCm).toFixed(1)}cm ${xCm > 0 ? "right" : "left"}` : null,
          Math.abs(yCm) >= 0.05 ? `${Math.abs(yCm).toFixed(1)}cm ${yCm > 0 ? "low" : "high"}` : null,
        ].filter(Boolean);
        return parts.length === 0 ? "None" : parts.join(", ");
      },
      radius: (radiusCm: string) => `About 60% land within ${radiusCm}cm`,
      noPositions: "No arrows with a position (number input does not keep positions)",
      tooFew: (count: number) => `Too few arrows with a position (${count}) to read the offset yet`,
      offCenter: "The group is clearly off center. Adjusting the sight should help.",
      onCenter: "The offset is small enough to be chance. The sight looks fine as it is.",
    },
    steadiness: {
      title: "Usual range of an end",
      lead: "Half of your ends fall within this range. A narrower range means steadier shooting.",
      endSize: (arrows: number, ends: number) => `${arrows}-arrow ends (${ends})`,
      range: (lower: string, upper: string) => `${lower} to ${upper}${t.unit.point}`,
      average: (average: string) => `Average ${average}`,
    },
    byEnd: {
      title: "Average by end",
      lead: "See whether the first ends are weak or the score drops late (average per arrow).",
      halves: (first: string, second: string) => `First half ${first}, second half ${second}`,
      end: (number: number) => `End ${number}`,
    },
    byCondition: {
      title: "Average by place, weather and wind",
      lead: "Average per arrow. Choose a distance above first, since mixed distances hide the difference.",
      name: {
        place: t.place,
        venue: t.venue,
        weather: t.weather,
        wind_speed: t.windSpeed,
        wind_direction: t.windDirection,
      },
    },
  },
  ranking: {
    title: t.ranking,
    organization: t.affiliation,
    organizationHint: "Type the start of a name and choose a suggestion to filter. Leave empty for all",
    region: "Region ID",
    empty: "No data found",
    visibilityNote: "Only people who share their ranking (with everyone, or with your group) are listed.",
    period: "Period",
    periodOption: {
      month: "Monthly",
      year: "Yearly",
      total: t.allPeriod,
    },
    metric: "Rank by",
    metricOption: {
      total_score: t.totalPoints,
      average_round_score: "Average per round",
      average_point_score: "Average per arrow",
    },
    bowType: t.bowType,
    distance: t.distance,
    unit: {
      total_score: t.unit.point,
      average_round_score: " pts/round",
      average_point_score: " pts/arrow",
    },
    rounds: (count: number) => `${count} ${count === 1 ? "round" : "rounds"}`,
  },
};

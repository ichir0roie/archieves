import { useElementWidth } from "@/hooks/useElementWidth";
import { axisTicks, SMOOTHING_DAYS, type TrendPoint } from "@/lib/score/trend";
import { useT, type Texts } from "@/lib/text";

type Props = {
  points: TrendPoint[];
  /** 軸の名前(「ラウンド平均」など)。読み上げに使う */
  axisLabel: string;
};

const FALLBACK_WIDTH = 340;
const CHART_HEIGHT = 240;
const PADDING = { top: 12, right: 14, bottom: 26, left: 40 };
/** 日付の文字どうしの間隔(px) */
const DATE_LABEL_WIDTH = 60;

function formatDate(T: Texts, iso: string): string {
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return T.none;
  return new Intl.DateTimeFormat(T.intlLocale, {
    month: "numeric",
    day: "numeric",
  }).format(d);
}

/** 日ごとの平均を点で、直近の記録日ぶんの平均を線で描く */
export default function ScoreTrendChart({ points: series, axisLabel }: Props) {
  const T = useT();
  const [ref, width] = useElementWidth<HTMLDivElement>(FALLBACK_WIDTH);
  if (series.length === 0) {
    return <p className="status empty">{T.stats.chart.empty}</p>;
  }

  const ticks = axisTicks(series.map((point) => point.value));
  const low = ticks[0];
  const high = ticks[ticks.length - 1];
  const innerWidth = width - PADDING.left - PADDING.right;
  const innerHeight = CHART_HEIGHT - PADDING.top - PADDING.bottom;
  const yOf = (value: number) => PADDING.top + ((high - value) / (high - low)) * innerHeight;
  const points = series.map((point, index) => ({
    ...point,
    x: PADDING.left + (series.length === 1 ? innerWidth / 2 : (index / (series.length - 1)) * innerWidth),
    y: yOf(point.value),
  }));
  const linePath = points
    .map((point, index) => `${index === 0 ? "M" : "L"}${point.x} ${yOf(point.smoothed)}`)
    .join(" ");
  const labelEvery = Math.max(1, Math.ceil(points.length / Math.max(1, Math.floor(innerWidth / DATE_LABEL_WIDTH))));

  return (
    <div className="ScoreTrendChart panel chart stack tight">
      <div ref={ref}>
        <svg
          viewBox={`0 0 ${width} ${CHART_HEIGHT}`}
          role="img"
          aria-label={T.stats.chart.ariaLabel(axisLabel)}
        >
          {ticks.map((value) => (
            <g key={value}>
              <line
                className="grid"
                x1={PADDING.left}
                x2={width - PADDING.right}
                y1={yOf(value)}
                y2={yOf(value)}
              />
              <text
                className="label"
                x={PADDING.left - 6}
                y={yOf(value) + 4}
                textAnchor="end"
              >
                {value}
              </text>
            </g>
          ))}
          {points.length > 1 && (
            <path
              className="line"
              d={linePath}
            />
          )}
          {points.map((point) => (
            <g key={point.date}>
              <title>
                {T.stats.chart.pointTitle(
                  formatDate(T, point.date),
                  point.value.toFixed(1),
                  point.count,
                  point.smoothed.toFixed(1),
                )}
              </title>
              <circle
                className="dot day"
                cx={point.x}
                cy={point.y}
                r={4}
              />
              {/* 小さい点でも指・マウスで引けるようにする */}
              <circle
                className="hit"
                cx={point.x}
                cy={point.y}
                r={12}
              />
            </g>
          ))}
          {/* 新しい日を必ず出したいので、右端から数えて間引く */}
          {points.map(
            (point, index) =>
              (points.length - 1 - index) % labelEvery === 0 && (
                <text
                  key={point.date}
                  className="label"
                  x={point.x}
                  y={CHART_HEIGHT - 8}
                  textAnchor={points.length > 1 && index === points.length - 1 ? "end" : "middle"}
                >
                  {formatDate(T, point.date)}
                </text>
              ),
          )}
        </svg>
      </div>
      <div className="chart-legend small muted">
        <span className="legend-dot">{T.stats.chart.legendDay}</span>
        <span className="legend-line">{T.stats.chart.legendSmoothed(SMOOTHING_DAYS)}</span>
      </div>
    </div>
  );
}

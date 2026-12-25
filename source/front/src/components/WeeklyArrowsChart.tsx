import type { PracticeWeek } from "@/lib/api";
import { useT } from "@/lib/text";

// スマホの幅とほぼ同じ大きさで描き、軸の文字が縮んで読めなくならないようにする
const WIDTH = 360;
const HEIGHT = 170;
const PADDING = { top: 18, right: 6, bottom: 22, left: 34 };
const BAR_WIDTH = 16;
const CORNER = 4;

/** 上の角だけを丸めた棒。低い棒は丸みを高さに合わせる */
function barPath(x: number, y: number, height: number): string {
  const r = Math.min(CORNER, height);
  return `M${x} ${y + height}V${y + r}Q${x} ${y} ${x + r} ${y}H${x + BAR_WIDTH - r}Q${x + BAR_WIDTH} ${y} ${x + BAR_WIDTH} ${y + r}V${y + height}Z`;
}

/** 週ごとの射数の棒グラフ。目標は、その週の棒に掛かる線で出す(目標は途中で変えられるため) */
export default function WeeklyArrowsChart({ weeks }: { weeks: ReadonlyArray<PracticeWeek> }) {
  const T = useT();
  const highest = Math.max(...weeks.map((week) => Math.max(week.arrows, week.goal ?? 0)), 1);
  const step = Math.pow(10, Math.max(0, Math.floor(Math.log10(highest)) - 1));
  // 2 等分の目盛りが整数になるよう、上限を 2 * step の倍数にする
  const axisMax = Math.ceil(highest / (2 * step)) * 2 * step;
  const innerHeight = HEIGHT - PADDING.top - PADDING.bottom;
  const slot = (WIDTH - PADDING.left - PADDING.right) / weeks.length;
  const yOf = (arrows: number) => PADDING.top + (1 - arrows / axisMax) * innerHeight;
  const last = weeks.length - 1;

  return (
    <div className="WeeklyArrowsChart chart">
      <svg
        viewBox={`0 0 ${WIDTH} ${HEIGHT}`}
        role="img"
        aria-label={T.goal.chart.ariaLabel}
      >
        {[0, axisMax / 2, axisMax].map((value) => (
          <g key={value}>
            <line
              className={value === 0 ? "axis" : "grid"}
              x1={PADDING.left}
              x2={WIDTH - PADDING.right}
              y1={yOf(value)}
              y2={yOf(value)}
            />
            <text
              className="label"
              x={PADDING.left - 5}
              y={yOf(value) + 4}
              textAnchor="end"
            >
              {value}
            </text>
          </g>
        ))}
        {weeks.map((week, index) => {
          const left = PADDING.left + slot * index;
          const center = left + slot / 2;
          return (
            <g
              key={week.start}
              className="WeekBar"
            >
              <title>{T.goal.chart.barTitle(T.goal.date(week.start), week.arrows, week.goal)}</title>
              {/* 細い棒でも指・マウスで引けるよう、列の全体を当たりにする */}
              <rect
                className="hit"
                x={left}
                y={PADDING.top}
                width={slot}
                height={innerHeight}
              />
              {week.arrows > 0 && (
                <path
                  className="bar"
                  d={barPath(center - BAR_WIDTH / 2, yOf(week.arrows), innerHeight * (week.arrows / axisMax))}
                />
              )}
              {week.goal !== null && (
                <line
                  className="goal"
                  x1={left}
                  x2={left + slot}
                  y1={yOf(week.goal)}
                  y2={yOf(week.goal)}
                />
              )}
              {index === last && (
                <text
                  className="label current"
                  x={center}
                  y={yOf(Math.max(week.arrows, week.goal ?? 0)) - 5}
                  textAnchor="middle"
                >
                  {week.arrows}
                </text>
              )}
              {(last - index) % 3 === 0 && (
                <text
                  className="label"
                  x={center}
                  y={HEIGHT - 6}
                  textAnchor="middle"
                >
                  {index === last ? T.goal.chart.thisWeek : T.goal.date(week.start)}
                </text>
              )}
            </g>
          );
        })}
      </svg>
    </div>
  );
}

import type { ReactNode } from "react";
import ArrowGroupCard from "@/components/ArrowGroupCard";
import BarList from "@/components/BarList";
import type { ConditionScore, ScoreAnalysis } from "@/lib/api";
import {
  arrowPercent,
  comparableConditions,
  hasEndOrder,
  maxCount,
  scoreLabel,
} from "@/lib/score/analysis";
import { MAX_RING_SCORE } from "@/lib/score/scoreConfig";
import { useT, type Texts } from "@/lib/text";

/** 改善のための分析。手法と式の説明は docs/analysis-methods.md */
export default function ScoreAnalysisSections({ analysis }: { analysis: ScoreAnalysis }) {
  const T = useT();
  const t = T.stats.analysis;
  const conditions = comparableConditions(analysis.conditions);
  if (analysis.arrow_count === 0) return null;

  return (
    <>
      <Section
        className="AnalysisDistribution"
        title={t.distribution.title}
        lead={t.distribution.lead}
      >
        <div className="panel">
          <BarList
            label={t.distribution.title}
            rows={analysis.distribution.map((row) => ({
              key: String(row.score),
              label: scoreLabel(row.score),
              ratio: row.count / maxCount(analysis.distribution),
              value: t.distribution.count(row.count),
              note: t.distribution.percent(Math.round(arrowPercent(row.count, analysis.arrow_count))),
            }))}
          />
        </div>
      </Section>

      <Section
        className="AnalysisGroups"
        title={t.groups.title}
        lead={t.groups.lead}
      >
        <div className="group-cards">
          {analysis.groups.map((group) => (
            <ArrowGroupCard
              key={[group.bow_type, group.distance_m, group.target_type].join("/")}
              group={group}
            />
          ))}
        </div>
      </Section>

      {analysis.steadiness.length > 0 && (
        <Section
          className="AnalysisSteadiness"
          title={t.steadiness.title}
          lead={t.steadiness.lead}
        >
          <ul className="panel steady-list">
            {analysis.steadiness.map((row) => (
              <li key={row.end_size}>
                <span className="muted small">{t.steadiness.endSize(row.end_size, row.end_count)}</span>
                <span className="steady-range">{t.steadiness.range(oneDecimal(row.lower), oneDecimal(row.upper))}</span>
                <span className="muted small">{t.steadiness.average(row.average.toFixed(1))}</span>
              </li>
            ))}
          </ul>
        </Section>
      )}

      {hasEndOrder(analysis.by_end) && (
        <Section
          className="AnalysisByEnd"
          title={t.byEnd.title}
          lead={t.byEnd.lead}
        >
          <div className="panel stack tight">
            {analysis.halves && (
              <p className="AnalysisHalves">
                {t.byEnd.halves(perArrow(analysis.halves.first), perArrow(analysis.halves.second))}
              </p>
            )}
            <BarList
              label={t.byEnd.title}
              rows={analysis.by_end.map((row) => ({
                key: String(row.number),
                label: t.byEnd.end(row.number),
                ratio: row.average_score / MAX_RING_SCORE,
                value: perArrow(row.average_score),
                note: t.arrows(row.arrow_count),
              }))}
            />
          </div>
        </Section>
      )}

      {conditions.length > 0 && (
        <Section
          className="AnalysisByCondition"
          title={t.byCondition.title}
          lead={t.byCondition.lead}
        >
          {conditions.map(({ condition, rows }) => (
            <div
              key={condition}
              className="panel stack tight"
              data-condition={condition}
            >
              <span className="section-label">{t.byCondition.name[condition]}</span>
              <BarList
                label={t.byCondition.name[condition]}
                rows={rows.map((row) => ({
                  key: row.value,
                  label: conditionLabel(T, row),
                  ratio: row.average_score / MAX_RING_SCORE,
                  value: perArrow(row.average_score),
                  note: t.arrows(row.arrow_count),
                }))}
              />
            </div>
          ))}
        </Section>
      )}
    </>
  );
}

function Section({
  className,
  title,
  lead,
  children,
}: {
  className: string;
  title: string;
  /** 何が分かるか */
  lead: string;
  children: ReactNode;
}) {
  return (
    <section className={`${className} analysis-section stack tight`}>
      <h2>{title}</h2>
      <p className="muted small">{lead}</p>
      {children}
    </section>
  );
}

/** 矢一本の平均。0.05 点の差でも 72 本で 4 点近くになるので、小数 2 桁まで出す */
function perArrow(average: number): string {
  return average.toFixed(2);
}

function oneDecimal(value: number): string {
  return Number.isInteger(value) ? String(value) : value.toFixed(1);
}

/** 場所は本人が書いた名前、ほかは選択肢の表示名 */
function conditionLabel(T: Texts, { condition, value }: ConditionScore): string {
  const labels: Record<ConditionScore["condition"], Record<string, string>> = {
    place: {},
    venue: T.options.venue,
    weather: T.options.weather,
    wind_speed: T.options.windSpeed,
    wind_direction: T.options.windDirection,
  };
  return labels[condition][value] ?? value;
}

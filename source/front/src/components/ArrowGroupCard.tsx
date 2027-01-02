import TargetRings from "@/components/TargetRings";
import type { ArrowGroup } from "@/lib/api";
import { groupOnTarget } from "@/lib/score/analysis";
import { useT } from "@/lib/text";

/** 的の直径を 100 とした枠。的の外に集まりがはみ出しても見えるよう、周りに余白を付ける */
const SIZE = 100;
const MARGIN = 6;

/** 一つの弓・距離・的の、矢の集まりの中心と広がり。直すのが照準か射形かを言葉で添える */
export default function ArrowGroupCard({ group }: { group: ArrowGroup }) {
  const T = useT();
  const t = T.stats.analysis.groups;
  const onTarget = groupOnTarget(group);
  const bow = group.bow_type === null ? null : (T.options.bowType[group.bow_type] ?? group.bow_type);
  const target = T.options.targetType[group.target_type] ?? group.target_type;

  return (
    <div
      className="ArrowGroupCard panel stack tight"
      data-distance={group.distance_m}
    >
      <div className="group-head">
        <span className="group-title">{t.name(bow, group.distance_m, target)}</span>
        <span className="muted small">{t.average(group.average_score.toFixed(1), group.arrow_count)}</span>
      </div>
      {onTarget && group.center_x_cm !== null && group.center_y_cm !== null && group.spread_cm !== null ? (
        <div className="group-body">
          <svg
            className="group-target"
            viewBox={`${-MARGIN} ${-MARGIN} ${SIZE + MARGIN * 2} ${SIZE + MARGIN * 2}`}
            role="img"
            aria-label={t.mapLabel}
          >
            <TargetRings size={SIZE} />
            {/* どの帯の上でも見えるよう、白い線に黒い線を重ねる */}
            {["group-spread under", "group-spread"].map((className) => (
              <circle
                key={className}
                className={className}
                cx={onTarget.x * SIZE}
                cy={onTarget.y * SIZE}
                r={onTarget.radius * SIZE}
              />
            ))}
            <circle
              className="group-center"
              cx={onTarget.x * SIZE}
              cy={onTarget.y * SIZE}
              r={2.2}
            />
          </svg>
          <dl className="group-values">
            <div>
              <dt>{t.center}</dt>
              <dd className="GroupCenter">{t.offset(group.center_x_cm, group.center_y_cm)}</dd>
            </div>
            <div>
              <dt>{t.spread}</dt>
              <dd className="GroupSpread">{t.radius(group.spread_cm.toFixed(1))}</dd>
            </div>
          </dl>
        </div>
      ) : (
        <p className="muted small">{t.noPositions}</p>
      )}
      {onTarget && (
        <p className="GroupReading small">
          {group.is_off_center === null
            ? t.tooFew(group.positioned_count)
            : group.is_off_center
              ? t.offCenter
              : t.onCenter}
        </p>
      )}
    </div>
  );
}

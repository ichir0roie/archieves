import type { PointRead } from "@/lib/api";
import type { EndPhotoBackground } from "@/lib/photo/endPhotoBackground";
import { X_SCORE } from "@/lib/score/scoreConfig";
import { ringClass, zoneRadiusRatio } from "@/lib/score/scoreFunctions";
import { useT } from "@/lib/text";

type Props = {
  points: Array<Pick<PointRead, "x" | "y">>;
  /** 読み上げの名前。既定はゲーム・ラウンドの「すべての矢の位置」 */
  label?: string;
  /** 的の後ろに敷く補正した写真(一エンドの的)。敷いたときは帯を塗らず、線だけを描く */
  photo?: EndPhotoBackground | null;
};

/** 辺を 100 とした枠の中心。座標は的の入力と同じく、枠に対する 0〜1 の割合(0.5 が中心) */
const SIZE = 100;

/**
 * 記録したすべての矢の位置を、一枚の的に重ねて描く。
 * (0, 0) は位置の無い矢(かつて点数だけを入力した記録)の値、null は数字だけの入力の矢なので描かない。
 */
export function hasPosition<P extends Pick<PointRead, "x" | "y">>(
  point: P,
): point is P & { x: number; y: number } {
  return point.x != null && point.y != null && !(point.x === 0 && point.y === 0);
}

export default function ArrowMap({ points, label, photo }: Props) {
  const T = useT();
  const placed = points.filter(hasPosition);
  // 外側の帯から順に重ねる
  const scores = Array.from({ length: X_SCORE }, (_, index) => index + 1);

  return (
    <svg
      className="ArrowMap arrow-map"
      viewBox={`0 0 ${SIZE} ${SIZE}`}
      role="img"
      aria-label={label ?? T.profile.scoreView.arrowMapLabel}
    >
      {photo && (
        <image
          href={photo.url}
          x={-photo.extent * SIZE}
          y={-photo.extent * SIZE}
          width={(1 + 2 * photo.extent) * SIZE}
          height={(1 + 2 * photo.extent) * SIZE}
          preserveAspectRatio="none"
        />
      )}
      {scores.map((score) => (
        <circle
          key={score}
          className={ringClass(score)}
          cx={SIZE / 2}
          cy={SIZE / 2}
          r={(SIZE / 2) * zoneRadiusRatio(score)}
          fill={photo ? "none" : "var(--ring)"}
          stroke={photo ? "rgb(255 255 255 / 0.6)" : "#6a7080"}
          strokeWidth={0.2}
        />
      ))}
      {placed.map((point, index) => (
        <circle
          key={index}
          cx={point.x * SIZE}
          cy={point.y * SIZE}
          r={1.2}
          fill="#fff"
          stroke="#000"
          strokeWidth={0.5}
        />
      ))}
    </svg>
  );
}

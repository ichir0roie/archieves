import { X_SCORE } from "@/lib/score/scoreConfig";
import { ringClass, zoneRadiusRatio } from "@/lib/score/scoreFunctions";

type Props = {
  /** 的の直径(SVG の座標)。左上を (0, 0) に描く */
  size: number;
  /** 写真の上に重ねる。帯を塗らず、線だけを描く */
  outlined?: boolean;
};

/** 的の帯。SVG の中に置く */
export default function TargetRings({ size, outlined = false }: Props) {
  // 外側の帯から順に重ねる
  const scores = Array.from({ length: X_SCORE }, (_, index) => index + 1);
  return scores.map((score) => (
    <circle
      key={score}
      className={ringClass(score)}
      cx={size / 2}
      cy={size / 2}
      r={(size / 2) * zoneRadiusRatio(score)}
      fill={outlined ? "none" : "var(--ring)"}
      stroke={outlined ? "rgb(255 255 255 / 0.6)" : "#6a7080"}
      strokeWidth={0.2}
    />
  ));
}

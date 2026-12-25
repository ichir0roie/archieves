import { windText, type GameConditions } from "@/lib/score/conditions";
import { useT } from "@/lib/text";

type Props = {
  place: string | null;
  conditions: GameConditions;
};

/** スコアの画面に出す、ゲームの場所・屋内外・天気・風。書いたものだけを並べ、何も無ければ何も出さない */
export default function GameConditionList({ place, conditions }: Props) {
  const T = useT();
  const items = [
    { label: T.terms.place, value: place },
    { label: T.terms.venue, value: conditions.venue && T.options.venue[conditions.venue] },
    { label: T.terms.weather, value: conditions.weather && T.options.weather[conditions.weather] },
    { label: T.terms.wind, value: windText(T, conditions) },
  ].filter((item) => item.value !== null);
  if (items.length === 0) return null;

  return (
    <dl className="GameConditionList shared-game-details small">
      {items.map((item) => (
        <div key={item.label}>
          <dt className="muted">{item.label}</dt>
          <dd>{item.value}</dd>
        </div>
      ))}
    </dl>
  );
}

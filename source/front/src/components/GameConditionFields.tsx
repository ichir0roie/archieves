"use client";

import { useState } from "react";
import Combobox from "@/components/Combobox";
import Field from "@/components/Field";
import Segment from "@/components/Segment";
import { useLoad } from "@/hooks/useLoad";
import { listRecentPlaces } from "@/lib/api";
import {
  VENUES,
  WEATHERS,
  WIND_DIRECTIONS,
  WIND_SPEEDS,
  windText,
  withoutMeaningless,
  type GameConditions,
} from "@/lib/score/conditions";
import { PLACE_MAX_LENGTH } from "@/lib/score/scoreConfig";
import { useT } from "@/lib/text";

/** 書かなくてもよい、ゲームの状況の欄の値。場所は打ちかけのまま持つ */
export type GameConditionDraft = GameConditions & {
  placeText: string;
};

type Props = {
  draft: GameConditionDraft;
  onChange: (patch: Partial<GameConditionDraft>) => void;
};

type ChoiceProps<V extends string> = {
  label: string;
  options: ReadonlyArray<V>;
  labels: Record<V, string>;
  value: V | null;
  onChange: (value: V | null) => void;
  hint?: string;
};

/** 選ばなくてもよい択一。選んだボタンをもう一度押すと、選んでいない状態に戻る */
function Choice<V extends string>({ label, options, labels, value, onChange, hint }: ChoiceProps<V>) {
  return (
    <div className="field">
      <span className="field-label">{label}</span>
      <Segment<V | "">
        label={label}
        options={options.map((option) => ({ value: option, label: labels[option] }))}
        value={value ?? ""}
        onChange={(next) => onChange(next === value || next === "" ? null : next)}
      />
      {hint && <span className="hint">{hint}</span>}
    </div>
  );
}

/**
 * ゲームをした場所と、屋内外・天気・風。書かなくても始められるので、閉じた一行にしておき、
 * 見出しの横に今の値だけを出す
 */
export default function GameConditionFields({ draft, onChange }: Props) {
  const T = useT();
  // ゲームは API を叩かずに始められるようにしてあるので、候補は欄を開いたときに初めて読む。
  // 候補が読めなくても、打ち込めば足りるので知らせない
  const [opened, setOpened] = useState(false);
  const places =
    useLoad(() => (opened ? listRecentPlaces() : Promise.resolve([])), [opened]).data ?? [];
  const typed = draft.placeText.trim();
  // 選んだ場所と同じ文字のときは、別の場所に選び直せるよう全部を出す
  const narrowed = places.includes(typed) ? places : places.filter((place) => place.includes(typed));

  const chosen = [
    typed || null,
    draft.venue && T.options.venue[draft.venue],
    draft.weather && T.options.weather[draft.weather],
    windText(T, draft),
  ].filter((value) => value !== null);

  function choose(patch: Partial<GameConditions>) {
    const { venue, weather, windSpeed, windDirection } = draft;
    onChange(withoutMeaningless({ venue, weather, windSpeed, windDirection, ...patch }));
  }

  return (
    <details
      className="GameConditions conditions"
      onToggle={(e) => {
        if (e.currentTarget.open) setOpened(true);
      }}
    >
      <summary>
        <span className="conditions-title">{T.game.setup.conditions}</span>
        <span className="GameConditionsValue conditions-value">
          {chosen.length > 0 ? chosen.join(T.game.conditionSeparator) : T.notSet}
        </span>
      </summary>
      <div className="stack">
        <span className="hint muted small">{T.game.setup.conditionsHint}</span>
        <Field
          label={T.game.setup.place}
          hint={T.game.setup.placeHint}
        >
          {(id) => (
            <Combobox
              id={id}
              value={draft.placeText}
              maxLength={PLACE_MAX_LENGTH}
              onInput={(placeText) => onChange({ placeText })}
              onSelect={(option) => onChange({ placeText: option.label })}
              options={narrowed.map((label, index) => ({ id: index, label }))}
            />
          )}
        </Field>
        <Choice
          label={T.terms.venue}
          options={VENUES}
          labels={T.options.venue}
          value={draft.venue}
          onChange={(venue) => choose({ venue })}
        />
        {draft.venue !== "indoor" && (
          <>
            <Choice
              label={T.terms.weather}
              options={WEATHERS}
              labels={T.options.weather}
              value={draft.weather}
              onChange={(weather) => choose({ weather })}
            />
            <Choice
              label={T.terms.windSpeed}
              options={WIND_SPEEDS}
              labels={T.options.windSpeed}
              value={draft.windSpeed}
              onChange={(windSpeed) => choose({ windSpeed })}
            />
            {draft.windSpeed !== "calm" && (
              <Choice
                label={T.terms.windDirection}
                options={WIND_DIRECTIONS}
                labels={T.options.windDirection}
                value={draft.windDirection}
                onChange={(windDirection) => choose({ windDirection })}
                hint={T.game.setup.windDirectionHint}
              />
            )}
          </>
        )}
      </div>
    </details>
  );
}

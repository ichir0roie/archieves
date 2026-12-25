"use client";

import { useState } from "react";
import Combobox from "@/components/Combobox";
import Field from "@/components/Field";
import { useLoad } from "@/hooks/useLoad";
import { listRecentPlaces } from "@/lib/api";
import { PLACE_MAX_LENGTH } from "@/lib/score/scoreConfig";
import { useT } from "@/lib/text";

/** 書かなくてもよい、ゲームの状況の欄の値。場所は打ちかけのまま持つ */
export type GameConditionDraft = {
  placeText: string;
};

type Props = {
  draft: GameConditionDraft;
  onChange: (patch: Partial<GameConditionDraft>) => void;
};

/**
 * ゲームをした場所。書かなくても始められるので、閉じた一行にしておき、見出しの横に今の値だけを出す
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

  return (
    <details
      className="GameConditions conditions"
      onToggle={(e) => {
        if (e.currentTarget.open) setOpened(true);
      }}
    >
      <summary>
        <span className="conditions-title">{T.game.setup.conditions}</span>
        <span className="GameConditionsValue conditions-value">{typed || T.notSet}</span>
      </summary>
      <div className="stack">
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
      </div>
    </details>
  );
}

"use client";

import Modal from "@/components/Modal";
import type { SheetConflictKind } from "@/lib/score/scoreManager";
import type { ConflictChoice } from "@/lib/score/useScoreGame";
import { useT } from "@/lib/text";

type Props = {
  kind: SheetConflictKind;
  onChoose: (choice: ConflictChoice) => void;
  /** 決めずに入力に戻る */
  onClose: () => void;
};

const CHOICES: Record<SheetConflictKind, ReadonlyArray<ConflictChoice>> = {
  changed: ["overwrite", "saveAsNew", "reload"],
  gone: ["saveAsNew", "discard"],
};

/** 入力している間に、ほかの画面・端末でゲームが変わった・消えたとき、手元の記録をどうするかを尋ねる */
export default function SheetConflictModal({ kind, onChoose, onClose }: Props) {
  const T = useT();
  const text = T.game.entry.conflict;
  return (
    <Modal
      title={text[kind].title}
      onClose={onClose}
    >
      <div className="SheetConflict stack">
        <p>{text[kind].message}</p>
        {CHOICES[kind].map((choice) => (
          <div
            key={choice}
            className="stack tight"
          >
            <button
              type="button"
              className={`SheetConflict-${choice} block ${choice === "reload" || choice === "discard" ? "danger" : ""}`}
              onClick={() => onChoose(choice)}
            >
              {text.choices[choice].label}
            </button>
            <p className="muted small">{text.choices[choice].hint}</p>
          </div>
        ))}
      </div>
    </Modal>
  );
}

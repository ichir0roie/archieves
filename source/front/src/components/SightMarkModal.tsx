"use client";

import { useState } from "react";
import ApiErrorAlert from "@/components/ApiErrorAlert";
import Field from "@/components/Field";
import IntegerField, { parseInteger } from "@/components/IntegerField";
import Modal from "@/components/Modal";
import Segment from "@/components/Segment";
import {
  deleteSightMark,
  saveSightMark,
  toErrorDetails,
  type ErrorDetails,
  type SightMarkRead,
} from "@/lib/api";
import {
  BOW_TYPES,
  DEFAULT_BOW_TYPE,
  DEFAULT_DISTANCE_M,
  MAX_DISTANCE_M,
  MIN_DISTANCE_M,
} from "@/lib/score/scoreConfig";
import { SIGHT_MARK_NOTE_MAX_LENGTH, SIGHT_MARK_VALUE_MAX_LENGTH } from "@/lib/score/sightMarks";
import { toDateOnly } from "@/lib/toDateOnly";
import { useT } from "@/lib/text";

type Props = {
  /** 直す行。渡すと弓・距離・日は変えさせず、消すこともできる */
  mark?: SightMarkRead;
  /** 新しい行の弓・距離。渡すとそれに固定し、渡さなければ選ばせる */
  target?: { bowType: string; distanceM: number };
  /** 新しい行の値の初めの値(前の値から少しだけ直すことが多い) */
  initialValue?: string;
  onClose: () => void;
  /** 保存・削除が済んだあとに呼ぶ。呼ぶ側は読み直してモーダルを閉じる */
  onChanged: () => void;
};

/** 照準の目盛り帳の一行を書く・直す・消すモーダル */
export default function SightMarkModal({ mark, target, initialValue, onClose, onChanged }: Props) {
  const T = useT();
  const fixed = mark ? { bowType: mark.bow_type, distanceM: mark.distance_m } : target;
  const [chosenBow, setChosenBow] = useState<string>(DEFAULT_BOW_TYPE);
  const [distanceText, setDistanceText] = useState(String(DEFAULT_DISTANCE_M));
  const [value, setValue] = useState(mark?.value ?? initialValue ?? "");
  const [note, setNote] = useState(mark?.note ?? "");
  const [recordedOn, setRecordedOn] = useState(() => mark?.recorded_on ?? toDateOnly(new Date()));
  const [confirmingDelete, setConfirmingDelete] = useState(false);
  const [sending, setSending] = useState(false);
  const [error, setError] = useState<ErrorDetails | null>(null);

  const bowType = fixed?.bowType ?? chosenBow;
  const distanceM = fixed?.distanceM ?? parseInteger(distanceText, MIN_DISTANCE_M, MAX_DISTANCE_M);
  const canSave = !sending && value.trim() !== "" && distanceM !== null && recordedOn !== "";

  async function run(action: () => Promise<unknown>) {
    setSending(true);
    setError(null);
    try {
      await action();
      onChanged();
    } catch (e) {
      setError(toErrorDetails(e));
      setSending(false);
    }
  }

  function save() {
    if (!canSave || distanceM === null) return;
    run(() =>
      saveSightMark({
        bow_type: bowType,
        distance_m: distanceM,
        value: value.trim(),
        note: note.trim() || null,
        recorded_on: recordedOn,
      }),
    );
  }

  if (mark && confirmingDelete) {
    return (
      <Modal
        title={T.sightMarks.deleteTitle}
        onClose={onClose}
        actions={
          <>
            <button
              type="button"
              onClick={() => setConfirmingDelete(false)}
              disabled={sending}
            >
              {T.cancel}
            </button>
            <button
              type="button"
              className="SightMarkDeleteConfirm danger"
              onClick={() => run(() => deleteSightMark(mark.id))}
              disabled={sending}
            >
              {T.delete}
            </button>
          </>
        }
      >
        {error && <ApiErrorAlert error={error} />}
        <p>{T.sightMarks.deleteConfirm(T.sightMarks.date(mark.recorded_on), mark.value)}</p>
      </Modal>
    );
  }

  return (
    <Modal
      title={mark ? T.sightMarks.editTitle : T.sightMarks.addTitle}
      onClose={onClose}
      actions={
        <>
          {mark && (
            <button
              type="button"
              className="SightMarkDelete danger modal-actions-start"
              onClick={() => setConfirmingDelete(true)}
              disabled={sending}
            >
              {T.delete}
            </button>
          )}
          <button
            type="button"
            onClick={onClose}
            disabled={sending}
          >
            {T.cancel}
          </button>
          <button
            type="button"
            className="primary"
            onClick={save}
            disabled={!canSave}
          >
            {sending ? T.saving : T.save}
          </button>
        </>
      }
    >
      <div className="SightMarkForm stack">
        {error && <ApiErrorAlert error={error} />}
        {fixed ? (
          <b>{T.sightMarks.target(T.options.bowType[fixed.bowType] ?? fixed.bowType, fixed.distanceM)}</b>
        ) : (
          <>
            <div className="field">
              <span className="field-label">{T.terms.bowType}</span>
              <Segment
                label={T.terms.bowType}
                options={BOW_TYPES.map((bow) => ({ value: bow.id, label: T.options.bowType[bow.id] }))}
                value={chosenBow}
                onChange={setChosenBow}
              />
            </div>
            <IntegerField
              label={T.game.setup.distance}
              value={distanceText}
              onChange={setDistanceText}
              min={MIN_DISTANCE_M}
              max={MAX_DISTANCE_M}
            />
          </>
        )}
        <Field
          label={T.sightMarks.value}
          hint={T.sightMarks.valueHint}
          required
        >
          {(id) => (
            <input
              id={id}
              type="text"
              value={value}
              maxLength={SIGHT_MARK_VALUE_MAX_LENGTH}
              onChange={(e) => setValue(e.target.value)}
              autoFocus
            />
          )}
        </Field>
        <Field label={T.sightMarks.note}>
          {(id) => (
            <input
              id={id}
              type="text"
              value={note}
              maxLength={SIGHT_MARK_NOTE_MAX_LENGTH}
              onChange={(e) => setNote(e.target.value)}
            />
          )}
        </Field>
        {mark ? (
          <span className="muted small">{T.sightMarks.date(mark.recorded_on)}</span>
        ) : (
          <Field
            label={T.sightMarks.recordedOn}
            hint={T.sightMarks.recordedOnHint}
          >
            {(id) => (
              <input
                id={id}
                type="date"
                value={recordedOn}
                max={toDateOnly(new Date())}
                onChange={(e) => setRecordedOn(e.target.value)}
              />
            )}
          </Field>
        )}
      </div>
    </Modal>
  );
}

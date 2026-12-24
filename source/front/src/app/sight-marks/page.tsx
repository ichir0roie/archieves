"use client";

import { useState } from "react";
import ApiErrorAlert from "@/components/ApiErrorAlert";
import BackButton from "@/components/BackButton";
import PageHeader from "@/components/PageHeader";
import SightMarkModal from "@/components/SightMarkModal";
import { useLoad } from "@/hooks/useLoad";
import { listSightMarks, type SightMarkRead } from "@/lib/api";
import { getCurrentUser } from "@/lib/auth/currentUser";
import { saveSightMarksCache } from "@/lib/storage";
import { groupSightMarks, type SightMarkDistance } from "@/lib/score/sightMarks";
import { useT } from "@/lib/text";

/** 開いているモーダル。add は新しい弓・距離、update は今ある弓・距離の新しい値、edit は書いた行の直し */
type Editing =
  | { kind: "add" }
  | { kind: "update"; latest: SightMarkRead }
  | { kind: "edit"; mark: SightMarkRead };

/** 照準の目盛り帳。弓の種類と距離ごとに、今の値と前の値を出す */
export default function Page() {
  const T = useT();
  const [editing, setEditing] = useState<Editing | null>(null);
  // 書いた・消したあとに読み直すための鍵
  const [version, setVersion] = useState(0);
  const { data, loading, error } = useLoad(async () => {
    const marks = await listSightMarks();
    // ゲーム設定の画面は、この控えから前回の値を出す(hooks/useSightMarks.ts)
    const { userId } = await getCurrentUser();
    saveSightMarksCache(userId, marks);
    return marks;
  }, [version]);
  const bows = groupSightMarks(data ?? []);

  return (
    <div className="page">
      <PageHeader title={T.sightMarks.title} />
      <p className="game-note muted small">{T.sightMarks.description}</p>
      {error && <ApiErrorAlert error={error} />}
      {loading && !data && <p className="status empty">{T.loading}</p>}
      {data && bows.length === 0 && <p className="status empty">{T.sightMarks.empty}</p>}
      {bows.map((bow) => (
        <section
          key={bow.bowType}
          className="SightMarkBow stack tight"
        >
          <div className="section-label">{T.options.bowType[bow.bowType] ?? bow.bowType}</div>
          {bow.distances.map((distance) => (
            <SightMarkCard
              key={distance.distanceM}
              distance={distance}
              onUpdate={() => setEditing({ kind: "update", latest: distance.latest })}
              onEdit={(mark) => setEditing({ kind: "edit", mark })}
            />
          ))}
        </section>
      ))}
      {data && (
        <button
          type="button"
          className="SightMarkAdd primary block"
          onClick={() => setEditing({ kind: "add" })}
        >
          {T.sightMarks.add}
        </button>
      )}
      {editing && (
        <SightMarkModal
          mark={editing.kind === "edit" ? editing.mark : undefined}
          target={
            editing.kind === "update"
              ? { bowType: editing.latest.bow_type, distanceM: editing.latest.distance_m }
              : undefined
          }
          initialValue={editing.kind === "update" ? editing.latest.value : undefined}
          onClose={() => setEditing(null)}
          onChanged={() => {
            setEditing(null);
            setVersion((v) => v + 1);
          }}
        />
      )}
      <BackButton />
    </div>
  );
}

function SightMarkCard({
  distance,
  onUpdate,
  onEdit,
}: {
  distance: SightMarkDistance;
  onUpdate: () => void;
  onEdit: (mark: SightMarkRead) => void;
}) {
  const T = useT();
  return (
    <div
      className="SightMarkCard panel stack tight"
      data-distance={distance.distanceM}
    >
      <div className="sight-mark-head">
        <span className="sight-mark-distance">{distance.distanceM}m</span>
        <span className="SightMarkValue sight-mark-value">{distance.latest.value}</span>
        <button
          type="button"
          onClick={onUpdate}
        >
          {T.sightMarks.update}
        </button>
      </div>
      <ul className="sight-mark-history">
        {[distance.latest, ...distance.older].map((mark) => (
          <li key={mark.id}>
            <button
              type="button"
              className="SightMarkRow ghost small"
              aria-label={T.sightMarks.edit(T.sightMarks.date(mark.recorded_on), mark.value)}
              onClick={() => onEdit(mark)}
            >
              <span className="muted">{T.sightMarks.date(mark.recorded_on)}</span>
              <span>{mark.value}</span>
              {mark.note && <span className="muted">{mark.note}</span>}
            </button>
          </li>
        ))}
      </ul>
    </div>
  );
}

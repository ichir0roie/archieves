"use client";

import Link from "next/link";
import { useState } from "react";
import SightMarkModal from "@/components/SightMarkModal";
import { useSightMarks } from "@/hooks/useSightMarks";
import { SIGHT_MARKS_PATH, latestSightMark } from "@/lib/score/sightMarks";
import { useT } from "@/lib/text";

type Props = {
  bowType: string;
  distanceM: number;
  /** 目盛り帳の画面へのリンクも出す。記入の途中では、画面を離れさせないので出さない */
  withLink: boolean;
};

/** 選んだ弓・距離の、前回の照準。ゲームを始めるのには要らないので、距離の欄の下に小さく一行だけ出す */
export default function SightMarkLine({ bowType, distanceM, withLink }: Props) {
  const T = useT();
  const [writing, setWriting] = useState(false);
  const { marks, reload } = useSightMarks();
  const latest = latestSightMark(marks, bowType, distanceM);

  return (
    <div className="SightMarkLine sight-mark-line small">
      {latest && (
        <span className="SightMarkLatest">
          <span className="muted">{T.sightMarks.latest}</span> <b>{latest.value}</b>{" "}
          <span className="muted">{T.sightMarks.date(latest.recorded_on)}</span>
        </span>
      )}
      <button
        type="button"
        className="SightMarkWrite ghost small"
        onClick={() => setWriting(true)}
      >
        {latest ? T.sightMarks.rewrite : T.sightMarks.write}
      </button>
      {withLink && <Link href={SIGHT_MARKS_PATH}>{T.sightMarks.title}</Link>}
      {writing && (
        <SightMarkModal
          target={{ bowType, distanceM }}
          initialValue={latest?.value}
          onClose={() => setWriting(false)}
          onChanged={() => {
            setWriting(false);
            reload();
          }}
        />
      )}
    </div>
  );
}

"use client";

import PhotoCaptureButtons from "@/components/PhotoCaptureButtons";
import ScoreEntryActions from "@/components/ScoreEntryActions";
import type { ScoreInputProps } from "@/components/ScoreEntryShell";
import type { EndPhotoView } from "@/lib/photo/usePhotoQueue";
import { useT } from "@/lib/text";

/**
 * 写真モードの撮影で、推測し終える前のエンド(写真がまだ無い・端末で処理している・読めなかった)。
 * 処理している間は、ぐるぐるだけを出す(元の写真は重いので出さない)。推測し終えたら、推測した矢を的に
 * 入れて点数を出す画面(TargetCircleInput)に替わる
 */
export default function PhotoCaptureInput(props: ScoreInputProps) {
  const T = useT();
  const photo = props.photo;
  const view = photo?.view ?? null;

  return (
    <div className="PhotoCaptureInput target-input">
      {props.commentBar}
      <div className="photo-capture-area">
        {!view ? (
          <p className="PhotoEmpty photo-empty muted">{T.game.entry.photo.noPhoto}</p>
        ) : view.unreadable ? (
          <p className="PhotoStatus photo-status failed">{T.game.entry.photo.failed}</p>
        ) : (
          <div
            className="PhotoWaiting photo-waiting"
            role="status"
            aria-live="polite"
          >
            <div className="busy-card">
              <div className="spinner" />
              <span>{T.game.entry.photo.analyzing}</span>
              <span className="photo-waiting-hint">{T.game.entry.photo.analyzingHint}</span>
            </div>
          </div>
        )}
        {photo?.captureError && <p className="status error">{T.game.entry.photo[photo.captureError]}</p>}
        <PhotoCaptureButtons
          input={props}
          large
        />
      </div>
      <ScoreEntryActions {...props} />
    </div>
  );
}

/** 推測の結果(推測した矢の数・的を見つけられなかった) */
export function PhotoStatusText({ view, endSize }: { view: EndPhotoView; endSize: number }) {
  const T = useT();
  const text = T.game.entry.photo;
  if (!view.result) return null;
  if (!view.result.rectified) return <>{text.noTarget}</>;
  // 矢として入るのはエンドの本数までなので、数もそこで切る
  const count = Math.min(view.result.estimates.length, endSize);
  return <>{count > 0 ? text.estimates(count, endSize) : text.noEstimates}</>;
}

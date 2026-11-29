"use client";

import PhotoCaptureButtons from "@/components/PhotoCaptureButtons";
import ScoreEntryActions from "@/components/ScoreEntryActions";
import type { ScoreInputProps } from "@/components/ScoreEntryShell";
import type { EndPhotoView } from "@/lib/photo/usePhotoQueue";
import { useT } from "@/lib/text";

/**
 * 写真モードの撮影で、推測し終える前のエンド(写真がまだ無い・端末で処理している・読めなかった)。
 * 撮った写真はその場で端末で処理し(lib/photo/photoAnalysis.ts)、処理しているあいだはぐるぐるだけを出す
 * (元の写真は重いので出さない)。推測し終えたら、推測した矢を的に入れて点数を出す画面(TargetCircleInput)に
 * 替わる。写真は端末に置き、ゲームを終了したあとに送る(lib/photo/photoUploader.ts)ので、電波が無くても進める
 */
export default function PhotoCaptureInput(props: ScoreInputProps) {
  const T = useT();
  const photo = props.photo;
  const view = photo?.view ?? null;
  // 推測の結果を待っている(端末で処理している・置き場の写真を処理し直している)
  const waiting = view !== null && view.result === null && view.status !== "failed";

  return (
    <div className="PhotoCaptureInput target-input">
      {props.commentBar}
      <div className="photo-capture-area">
        {view ? (
          <figure className="PhotoPreview photo-preview">
            {(view.imageUrl || waiting) && (
              <div className="photo-preview-frame">
                {/* 署名付き URL・端末の写真は next/image の最適化に通せないので、そのまま出す */}
                {view.imageUrl && (
                  // eslint-disable-next-line @next/next/no-img-element
                  <img
                    // 撮り直したら作り直す。ブラウザは src を替えても新しい画像を読み終えるまで前の写真を出し続けるため
                    key={view.imageUrl}
                    src={view.imageUrl}
                    alt=""
                  />
                )}
                {waiting && (
                  <div
                    className="PhotoWaiting photo-waiting"
                    role="status"
                    aria-live="polite"
                  >
                    <div className="busy-card">
                      <div className="spinner" />
                      <span>
                        {view.status === "analyzing" ? T.game.entry.photo.analyzing : T.game.entry.photo.reprocessing}
                      </span>
                      <span className="photo-waiting-hint">{T.game.entry.photo.keepOpen}</span>
                    </div>
                  </div>
                )}
              </div>
            )}
            {/* 待っているあいだは、ぐるぐるの所に出す */}
            {!waiting && (
              <figcaption className={`PhotoStatus photo-status ${view.status}`}>
                <PhotoStatusText
                  view={view}
                  endSize={props.endSize}
                />
              </figcaption>
            )}
          </figure>
        ) : (
          <p className="PhotoEmpty photo-empty muted">{T.game.entry.photo.noPhoto}</p>
        )}
        {photo?.captureError && (
          <p className="status error">{T.game.entry.photo[photo.captureError]}</p>
        )}
        <PhotoCaptureButtons
          input={props}
          large
        />
      </div>
      <ScoreEntryActions {...props} />
    </div>
  );
}

/** 処理の結果(推測した矢の数・的を見つけられなかった)と、送りの状態を並べて出す */
export function PhotoStatusText({ view, endSize }: { view: EndPhotoView; endSize: number }) {
  const T = useT();
  const text = T.game.entry.photo;
  if (view.status === "analyzing") return <>{text.analyzing}</>;
  if (view.status === "failed") return <>{view.tooLarge ? text.tooLarge : text.failed}</>;
  const parts: string[] = [];
  if (view.result) {
    // 矢として入るのはエンドの本数までなので、数もそこで切る
    const count = Math.min(view.result.estimates.length, endSize);
    parts.push(!view.result.rectified ? text.noTarget : count > 0 ? text.estimates(count, endSize) : text.noEstimates);
  }
  switch (view.status) {
    case "stored":
      parts.push(text.stored);
      break;
    case "waitingToSend":
      parts.push(text.waitingToSend);
      break;
    case "processing":
      parts.push(text.processing);
      break;
    case "processed":
      parts.push(text.processed);
      break;
  }
  return <>{parts.join(" · ")}</>;
}

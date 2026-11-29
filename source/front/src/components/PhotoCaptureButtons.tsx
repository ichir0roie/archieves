"use client";

import type { ScoreInputProps } from "@/components/ScoreEntryShell";
import { useT } from "@/lib/text";

/**
 * 写真モードの撮影のボタン。推測し終えたエンドでは「次のエンドを撮る」を主にし、進むのを忘れて前のエンドの
 * 写真を撮り直さないようにする。ゲームの最後のエンドは先が無いので、撮り直すだけにする
 */
export default function PhotoCaptureButtons({ input: props, large }: { input: ScoreInputProps; large: boolean }) {
  const T = useT();
  const photo = props.photo;
  if (!photo) return null;
  const size = large ? " large" : "";
  if (photo.view?.result && props.canForwardEnd) {
    return (
      <div className="PhotoCaptureButtons photo-capture-buttons">
        <button
          type="button"
          className={`PhotoCaptureButton${size}`}
          disabled={props.disabled}
          onClick={photo.openCamera}
        >
          {T.game.entry.photo.retake}
        </button>
        <button
          type="button"
          className={`PhotoNextEndButton primary${size}`}
          disabled={props.disabled}
          onClick={() => {
            // カメラを開くのは押した操作の中でしかできないので、進めてからすぐ開く。撮った写真は
            // 撮り終えたときの位置(進めた先のエンド)に付く
            props.forwardEnd();
            photo.openCamera();
          }}
        >
          {T.game.entry.photo.takeNext}
        </button>
      </div>
    );
  }
  return (
    <button
      type="button"
      className={`PhotoCaptureButton block${photo.view ? "" : " primary"}${size}`}
      disabled={props.disabled}
      onClick={photo.openCamera}
    >
      {photo.view ? T.game.entry.photo.retake : T.game.entry.photo.take}
    </button>
  );
}

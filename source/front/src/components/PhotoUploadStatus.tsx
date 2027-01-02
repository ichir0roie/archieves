"use client";

import { usePathname } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { useSignedIn } from "@/components/AuthGate";
import { useOnResume } from "@/hooks/useOnResume";
import { getCurrentUser } from "@/lib/auth/currentUser";
import { listQueuedPhotos } from "@/lib/photo/photoStore";
import { GAME_RESTORED_EVENT, PHOTOS_RELEASED_EVENT, sendQueuedPhoto } from "@/lib/photo/photoUploader";
import { isPublicPath } from "@/lib/scoreShare";
import { useT } from "@/lib/text";

/**
 * 終了したゲームの写真を、撮った順に一枚ずつ送り(lib/photo/photoUploader.ts)、送っている間はその数を出す。
 * どの画面でも送れるよう、画面の枠に置く。送るのは、画面を開いたとき・ゲームを終了したとき・画面に戻ったとき・
 * 電波が戻ったとき。画面を閉じて止まったら、次に開いたときに続きを送る。
 * 撮ったエンドがゴミ箱の中の写真は、数に出さずに端末で待たせ、画面を開いたときとゲームを戻したときだけ送り直す。
 * 写真モードの記入画面では、撮るボタンと重ならないよう数を出さない(送るのは続ける)
 */
export default function PhotoUploadStatus() {
  const T = useT();
  const pathname = usePathname();
  const signedIn = useSignedIn();
  const enabled = signedIn && !isPublicPath(pathname);
  const [sub, setSub] = useState<string | null>(null);
  const [remaining, setRemaining] = useState(0);
  const [failed, setFailed] = useState(false);
  const running = useRef(false);
  const again = useRef(false);
  const retryMissing = useRef(false);

  useEffect(() => {
    if (!enabled) return;
    let cancelled = false;
    getCurrentUser().then(
      ({ userId }) => !cancelled && setSub(userId),
      () => {},
    );
    return () => {
      cancelled = true;
    };
  }, [enabled]);

  async function pump(s: string, includeMissing: boolean = false) {
    if (includeMissing) retryMissing.current = true;
    if (running.current) {
      again.current = true;
      return;
    }
    running.current = true;
    try {
      do {
        again.current = false;
        const withMissing = retryMissing.current;
        retryMissing.current = false;
        const photos = (await listQueuedPhotos(s)).filter(
          (photo) => photo.endId !== null && (withMissing || !photo.endMissing),
        );
        // 待たせている写真は、送り終えるまで数に入れない(ゲームがゴミ箱にある間、開くたびに出てしまう)
        setRemaining(photos.filter((photo) => !photo.endMissing).length);
        setFailed(false);
        let unsent = 0;
        for (const photo of photos) {
          const result = await sendQueuedPhoto(photo);
          if (photo.endMissing) continue;
          if (result === "failed") unsent += 1;
          else setRemaining((count) => Math.max(count - 1, 0));
        }
        setFailed(unsent > 0);
      } while (again.current);
    } finally {
      running.current = false;
    }
  }

  useEffect(() => {
    if (!sub) return;
    void pump(sub, true);
    const onTrigger = () => void pump(sub);
    const onRestored = () => void pump(sub, true);
    window.addEventListener(PHOTOS_RELEASED_EVENT, onTrigger);
    window.addEventListener(GAME_RESTORED_EVENT, onRestored);
    window.addEventListener("online", onTrigger);
    return () => {
      window.removeEventListener(PHOTOS_RELEASED_EVENT, onTrigger);
      window.removeEventListener(GAME_RESTORED_EVENT, onRestored);
      window.removeEventListener("online", onTrigger);
    };
  }, [sub]);

  useOnResume(() => {
    if (sub) void pump(sub);
  });

  if (!enabled || remaining === 0 || pathname === "/game/score-card") return null;
  const text = T.game.entry.photo;
  return (
    <div
      className={`PhotoUploadStatus photo-upload-status ${failed ? "failed" : ""}`}
      role="status"
      aria-live="polite"
    >
      {!failed && (
        <span
          className="spinner small"
          aria-hidden="true"
        />
      )}
      <span>{failed ? text.uploadFailed(remaining) : text.uploadingCount(remaining)}</span>
    </div>
  );
}

"use client";

import { usePathname } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { useSignedIn } from "@/components/AuthGate";
import { useOnResume } from "@/hooks/useOnResume";
import { getCurrentUser } from "@/lib/auth/currentUser";
import { listQueuedPhotos } from "@/lib/photo/photoStore";
import { PHOTOS_RELEASED_EVENT, sendQueuedPhoto } from "@/lib/photo/photoUploader";
import { isPublicPath } from "@/lib/scoreShare";
import { useT } from "@/lib/text";

const RETRY_DELAY_MS = 15_000;

/**
 * 終了したゲームの写真を送る係(lib/photo/photoUploader.ts)を回し、送っている間はその数を出す。
 * 送るのは画面を開いている間だけなので、閉じずに待ってもらう。どの画面でも送れるよう、画面の枠に置く。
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
  const retryTimer = useRef<number | null>(null);
  const subRef = useRef(sub);
  subRef.current = sub;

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

  async function readyPhotos() {
    const s = subRef.current;
    if (!s) return [];
    const photos = (await listQueuedPhotos(s)).filter((photo) => photo.endId !== null);
    setRemaining(photos.length);
    return photos;
  }

  function scheduleRetry() {
    if (retryTimer.current !== null) return;
    retryTimer.current = window.setTimeout(() => {
      retryTimer.current = null;
      if (document.visibilityState === "visible") void pump();
    }, RETRY_DELAY_MS);
  }

  /** 送れる写真を撮った順に送る。送れなければそこで止め、少しおいて続きから送る */
  async function pump() {
    if (running.current) {
      again.current = true;
      return;
    }
    running.current = true;
    try {
      do {
        again.current = false;
        let stuck = false;
        for (const photo of await readyPhotos()) {
          let result = await sendQueuedPhoto(photo);
          while (result === "again") {
            const latest = (await readyPhotos()).find((p) => p.id === photo.id);
            result = latest ? await sendQueuedPhoto(latest) : "done";
          }
          if (result === "done") continue;
          stuck = true;
          if (result === "notSent") break;
        }
        setFailed(stuck);
        if (stuck) scheduleRetry();
      } while (again.current);
      await readyPhotos();
    } finally {
      running.current = false;
    }
  }

  useEffect(() => {
    if (!sub) return;
    void pump();
    const onRelease = () => void pump();
    window.addEventListener(PHOTOS_RELEASED_EVENT, onRelease);
    window.addEventListener("online", onRelease);
    return () => {
      window.removeEventListener(PHOTOS_RELEASED_EVENT, onRelease);
      window.removeEventListener("online", onRelease);
      if (retryTimer.current !== null) window.clearTimeout(retryTimer.current);
      retryTimer.current = null;
    };
    // sub が決まったときに一度だけ
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [sub]);

  useOnResume(() => {
    if (sub) void pump();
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

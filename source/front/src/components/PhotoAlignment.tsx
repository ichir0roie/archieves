"use client";

import { useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { zoneRadiusRatio } from "@/lib/score/scoreFunctions";
import {
  applyHomography,
  defaultAlignment,
  handlesFromPoints,
  handlesHomography,
  handlesToPoints,
  moveHandles,
  type Point,
} from "@/lib/photo/alignment";
import { useT } from "@/lib/text";

type Props = {
  /** 元の写真 */
  src: string;
  /** 最初の 4 点(元の写真の幅・高さに対する割合)。無ければ写真の中央に置く */
  initial: Array<Point> | null;
  /** 4 点で補正し直す。できなければ false(画面に残って、もう一度押せる) */
  onSave: (points: Array<Point>) => Promise<boolean>;
  onClose: () => void;
};

/** 点を掴める、指からの距離(px)。これより遠くを押すと、全体を動かす */
const GRAB_PX = 44;
/** 動かしている点の周りを出す拡大鏡の倍率と大きさ(px) */
const LENS_ZOOM = 3;
const LENS_PX = 140;
/** 輪を描くときの、円の分け方 */
const RING_STEPS = 96;
/**
 * ガイドに描く線: 1 点の外(的の縁。上・右・下・左の点を置く線)・7 点の外(赤の外)・9 点の外(金の外)。
 * 全部の輪を描くと細かすぎて印刷の線と見比べにくい
 */
const GUIDE_SCORES = [1, 7, 9];

type Rect = { left: number; top: number; width: number; height: number };

type Drag = {
  pointerId: number;
  /** 掴んだ点(0〜3 は上・右・下・左)。null なら全体を動かす */
  index: number | null;
  fingerX: number;
  fingerY: number;
  start: Array<Point>;
};

/**
 * 写真の的を手で合わせる。元の写真の上に、的の縁(1 点の外)に置く上・右・下・左の 4 点を出し、そこから求めた
 * 的の輪と十字線を重ねて描く。
 *
 * - 点を動かすと、その点だけが動く。ほかの三点は動かさない
 * - 点の無い所をなぞると、全体を動かす
 *
 * 縁に置いた点も、縁に沿ってずれていると中の輪がずれる。十字線の交わる所が的の中心に来れば、斜めも合う。
 * 輪が印刷の線に重なったら、保存すると補正し直す。
 */
export default function PhotoAlignment({ src, initial, onSave, onClose }: Props) {
  const T = useT();
  const text = T.game.entry.photo;
  const frameRef = useRef<HTMLDivElement>(null);
  const [natural, setNatural] = useState<{ width: number; height: number } | null>(null);
  const [frame, setFrame] = useState<{ width: number; height: number }>({ width: 0, height: 0 });
  const [handles, setHandles] = useState<Array<Point> | null>(null);
  const [drag, setDrag] = useState<Drag | null>(null);
  const [saving, setSaving] = useState(false);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    const element = frameRef.current;
    if (!element) return;
    const update = () => setFrame({ width: element.clientWidth, height: element.clientHeight });
    update();
    const observer = new ResizeObserver(update);
    observer.observe(element);
    return () => observer.disconnect();
  }, []);

  // 写真を枠に収めて描く所(object-fit: contain と同じ計算)
  const rect: Rect | null =
    natural && frame.width > 0
      ? (() => {
          const scale = Math.min(frame.width / natural.width, frame.height / natural.height);
          const width = natural.width * scale;
          const height = natural.height * scale;
          return {
            left: (frame.width - width) / 2,
            top: (frame.height - height) / 2,
            width,
            height,
          };
        })()
      : null;

  /** 元の写真の px → 画面の px */
  const toScreen = ([x, y]: Point): Point =>
    rect && natural ? [rect.left + (x / natural.width) * rect.width, rect.top + (y / natural.height) * rect.height] : [0, 0];

  const homography = handles && handlesHomography(handles);
  const usable = homography !== null;
  const center = homography ? toScreen(applyHomography(homography, [0.5, 0.5])) : null;

  /** 的の縦と横の直径(縁から縁まで)。射影でも直線のまま写るので、向かい合う点を結ぶ */
  function crosshairPath(): string {
    if (!handles) return "";
    const [top, right, bottom, left] = handles.map(toScreen);
    return [
      [top, bottom],
      [left, right],
    ]
      .map(([[x1, y1], [x2, y2]]) => `M${x1.toFixed(1)},${y1.toFixed(1)} L${x2.toFixed(1)},${y2.toFixed(1)}`)
      .join(" ");
  }

  /** 的の割合で半径 r の円を、写真の上の折れ線にする */
  function ringPath(radius: number): string {
    if (!homography) return "";
    const parts: Array<string> = [];
    for (let i = 0; i <= RING_STEPS; i++) {
      const angle = (i / RING_STEPS) * Math.PI * 2;
      const point = applyHomography(homography, [
        0.5 + radius * Math.cos(angle),
        0.5 + radius * Math.sin(angle),
      ]);
      const [sx, sy] = toScreen(point);
      parts.push(`${i === 0 ? "M" : "L"}${sx.toFixed(1)},${sy.toFixed(1)}`);
    }
    return parts.join(" ");
  }

  function fingerPoint(event: React.PointerEvent<HTMLDivElement>): Point {
    const box = frameRef.current?.getBoundingClientRect();
    return box ? [event.clientX - box.left, event.clientY - box.top] : [0, 0];
  }

  function handlePointerDown(event: React.PointerEvent<HTMLDivElement>) {
    if (!handles || !rect || drag || saving) return;
    const [fx, fy] = fingerPoint(event);
    let nearest: number | null = null;
    let nearestDistance = GRAB_PX;
    handles.forEach((handle, index) => {
      const [sx, sy] = toScreen(handle);
      const distance = Math.hypot(sx - fx, sy - fy);
      if (distance <= nearestDistance) {
        nearest = index;
        nearestDistance = distance;
      }
    });
    event.currentTarget.setPointerCapture(event.pointerId);
    setDrag({
      pointerId: event.pointerId,
      index: nearest,
      fingerX: fx,
      fingerY: fy,
      start: handles,
    });
  }

  function handlePointerMove(event: React.PointerEvent<HTMLDivElement>) {
    if (!drag || drag.pointerId !== event.pointerId || !rect || !natural) return;
    const [fx, fy] = fingerPoint(event);
    const delta: Point = [
      ((fx - drag.fingerX) / rect.width) * natural.width,
      ((fy - drag.fingerY) / rect.height) * natural.height,
    ];
    setHandles(moveHandles(drag.start, drag.index, delta));
  }

  function handlePointerEnd(event: React.PointerEvent<HTMLDivElement>) {
    if (drag && drag.pointerId === event.pointerId) setDrag(null);
  }

  async function save() {
    if (!handles || !natural || saving) return;
    const points = handlesToPoints(handles, natural.width, natural.height);
    if (!points) return;
    setSaving(true);
    setFailed(false);
    const ok = await onSave(points);
    setSaving(false);
    if (!ok) setFailed(true);
  }

  const active = drag && drag.index !== null && handles ? toScreen(handles[drag.index]) : null;

  return createPortal(
    <div
      className="PhotoAlignment photo-alignment"
      role="dialog"
      aria-modal="true"
      aria-label={text.alignTitle}
    >
      <div className="photo-alignment-head">
        <ol className="photo-alignment-hint">
          {text.alignSteps.map((step) => (
            <li key={step}>{step}</li>
          ))}
        </ol>
        {handles && !usable && <p className="AlignmentInvalid status error">{text.alignInvalid}</p>}
        {failed && <p className="status error">{text.alignFailed}</p>}
      </div>
      <div
        ref={frameRef}
        className="PhotoAlignmentFrame photo-alignment-frame"
        onPointerDown={handlePointerDown}
        onPointerMove={handlePointerMove}
        onPointerUp={handlePointerEnd}
        onPointerCancel={handlePointerEnd}
      >
        {/* 署名付き URL は next/image の最適化に通せないので、そのまま出す */}
        {/* eslint-disable-next-line @next/next/no-img-element */}
        <img
          src={src}
          alt=""
          className="photo-alignment-image"
          onLoad={(event) => {
            const { naturalWidth: width, naturalHeight: height } = event.currentTarget;
            setNatural({ width, height });
            setHandles(
              (current) =>
                current ??
                (initial && handlesFromPoints(initial, width, height)) ??
                handlesFromPoints(defaultAlignment(width, height), width, height),
            );
          }}
        />
        {rect && handles && (
          <svg
            className="photo-alignment-overlay"
            width={frame.width}
            height={frame.height}
            aria-hidden="true"
          >
            <path
              d={crosshairPath()}
              className="alignment-crosshair"
            />
            {GUIDE_SCORES.map((score) => (
              <path
                key={score}
                d={ringPath(zoneRadiusRatio(score) / 2)}
                className="alignment-ring"
              />
            ))}
            {handles.map((point, index) => {
              const [sx, sy] = toScreen(point);
              return (
                <g key={index}>
                  <circle
                    cx={sx}
                    cy={sy}
                    r={drag?.index === index ? 7 : 10}
                    className="alignment-handle"
                  />
                  <text
                    x={sx}
                    y={sy - 16}
                    className="alignment-handle-label"
                  >
                    {text.alignHandles[index]}
                  </text>
                </g>
              );
            })}
            {center && (
              <g className="alignment-center">
                <circle
                  cx={center[0]}
                  cy={center[1]}
                  r={10}
                  className="alignment-center-mark"
                />
              </g>
            )}
          </svg>
        )}
        {rect && active && (
          // 動かしている点の周りを、指に隠れない上の方に拡大して出す
          <div
            className="photo-alignment-lens"
            style={{
              width: `${LENS_PX}px`,
              height: `${LENS_PX}px`,
              backgroundImage: `url("${src}")`,
              backgroundSize: `${rect.width * LENS_ZOOM}px ${rect.height * LENS_ZOOM}px`,
              backgroundPosition: `${LENS_PX / 2 - (active[0] - rect.left) * LENS_ZOOM}px ${
                LENS_PX / 2 - (active[1] - rect.top) * LENS_ZOOM
              }px`,
            }}
          />
        )}
      </div>
      <div className="photo-alignment-actions">
        <button
          type="button"
          className="PhotoAlignmentCancel"
          onClick={onClose}
          disabled={saving}
        >
          {text.alignCancel}
        </button>
        <button
          type="button"
          className="PhotoAlignmentSave primary"
          onClick={() => void save()}
          disabled={!usable || saving}
        >
          {saving ? text.alignSaving : text.alignSave}
        </button>
      </div>
    </div>,
    document.body,
  );
}

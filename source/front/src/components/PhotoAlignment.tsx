"use client";

import { useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { zoneRadiusRatio } from "@/lib/score/scoreFunctions";
import {
  applyHomography,
  defaultAlignment,
  handlesOf,
  isUsableShape,
  middleOf,
  moveMiddle,
  shapeFromPoints,
  shapeHomography,
  shapeToPoints,
  stretchShape,
  translateShape,
  type AlignmentShape,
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
/** 掴める点のうち、印刷の中心の番号(0〜3 は上・右・下・左) */
const MIDDLE = 4;

type Rect = { left: number; top: number; width: number; height: number };

type Drag = {
  pointerId: number;
  /** 掴んだ点(0〜3 は上・右・下・左、MIDDLE は中心)。null なら全体を動かす */
  index: number | null;
  fingerX: number;
  fingerY: number;
  start: AlignmentShape;
};

/**
 * 写真の的を手で合わせる。元の写真の上に、的の縁(1 点の外)の楕円と、印刷の中心を置き、
 * そこから求めた的の輪を重ねて描く(形の持ち方は lib/photo/alignment.ts の AlignmentShape)。
 *
 * 1. 点の無い所をなぞると、全体を動かす(十字線の交わる所を印刷の中心へ運ぶ)
 * 2. 十字線の端の上・右・下・左の点を動かすと、その側だけ楕円が伸び縮みする(中心は残る)。中心が残るので、
 *    楕円を縁に合わせるだけで斜めも直る。上・下は縦にだけ動き、右・左は上下に動かすと十字線の横ごと傾く
 * 3. 中心の丸を動かすと、縁の輪はそのままで、内の輪と十字線(端の点も)が寄る
 *
 * 輪が印刷の線に重なったら、保存すると補正し直す。
 */
export default function PhotoAlignment({ src, initial, onSave, onClose }: Props) {
  const T = useT();
  const text = T.game.entry.photo;
  const frameRef = useRef<HTMLDivElement>(null);
  const [natural, setNatural] = useState<{ width: number; height: number } | null>(null);
  const [frame, setFrame] = useState<{ width: number; height: number }>({ width: 0, height: 0 });
  const [shape, setShape] = useState<AlignmentShape | null>(null);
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

  const homography = shape && isUsableShape(shape) ? shapeHomography(shape) : null;
  const usable = homography !== null;
  const edges = shape && usable ? handlesOf(shape) : null;
  const handles = shape && edges ? [...edges, middleOf(shape)] : [];
  const center = handles.length ? toScreen(handles[MIDDLE]) : null;

  /** 的の縦と横の直径(縁から縁まで)。射影でも直線のまま写る */
  function crosshairPath(): string {
    if (!homography) return "";
    const diameters: Array<[Point, Point]> = [
      [
        [0.5, 0],
        [0.5, 1],
      ],
      [
        [0, 0.5],
        [1, 0.5],
      ],
    ];
    return diameters
      .map(([from, to]) => {
        const [x1, y1] = toScreen(applyHomography(homography, from));
        const [x2, y2] = toScreen(applyHomography(homography, to));
        return `M${x1.toFixed(1)},${y1.toFixed(1)} L${x2.toFixed(1)},${y2.toFixed(1)}`;
      })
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
    if (!shape || !rect || drag || saving) return;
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
      start: shape,
    });
  }

  function handlePointerMove(event: React.PointerEvent<HTMLDivElement>) {
    if (!drag || drag.pointerId !== event.pointerId || !rect || !natural) return;
    const [fx, fy] = fingerPoint(event);
    const delta: Point = [
      ((fx - drag.fingerX) / rect.width) * natural.width,
      ((fy - drag.fingerY) / rect.height) * natural.height,
    ];
    if (drag.index === null) {
      setShape(translateShape(drag.start, delta));
    } else if (drag.index === MIDDLE) {
      const [mx, my] = middleOf(drag.start);
      setShape(moveMiddle(drag.start, [mx + delta[0], my + delta[1]]));
    } else {
      setShape(stretchShape(drag.start, drag.index, delta));
    }
  }

  function handlePointerEnd(event: React.PointerEvent<HTMLDivElement>) {
    if (drag && drag.pointerId === event.pointerId) setDrag(null);
  }

  async function save() {
    if (!shape || !natural || !usable || saving) return;
    const points = shapeToPoints(shape, natural.width, natural.height);
    if (!points) return;
    setSaving(true);
    setFailed(false);
    const ok = await onSave(points);
    setSaving(false);
    if (!ok) setFailed(true);
  }

  const active = drag && drag.index !== null && handles.length ? toScreen(handles[drag.index]) : null;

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
        {shape && !usable && <p className="AlignmentInvalid status error">{text.alignInvalid}</p>}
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
            setShape(
              (current) =>
                current ??
                (initial && shapeFromPoints(initial, width, height)) ??
                shapeFromPoints(defaultAlignment(width, height), width, height),
            );
          }}
        />
        {rect && shape && (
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
            {handles.slice(0, MIDDLE).map((point, index) => {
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
                  r={drag?.index === MIDDLE ? 7 : 10}
                  className="alignment-center-handle"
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

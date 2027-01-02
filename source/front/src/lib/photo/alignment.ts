/**
 * 写真の的を手で合わせる 4 点と、その 4 点から求める射影(ホモグラフィ)。
 *
 * 4 点は、赤の帯の外の線(7 点の外)の上・右・下・左。API の services/photos.py の ALIGNMENT_TARGET_POINTS と同じ。
 * 写真の上の位置は、向きを直した元の写真の幅・高さに対する割合で持つ(API の PhotoAnalysisWrite の alignment_points)。
 */

import { invert, multiply, multiplyAll, project, type Mat3 } from "./vision/matrix";

export type Point = [number, number];

/** 赤の帯の外の線の半径(的に対する割合。的の縁は 0.5) */
export const ALIGNMENT_RADIUS = 0.2;

/** 4 点の、的の上の位置(的に対する割合)。上・右・下・左 */
export const ALIGNMENT_TARGET_POINTS: ReadonlyArray<Point> = [
  [0.5, 0.5 - ALIGNMENT_RADIUS],
  [0.5 + ALIGNMENT_RADIUS, 0.5],
  [0.5, 0.5 + ALIGNMENT_RADIUS],
  [0.5 - ALIGNMENT_RADIUS, 0.5],
];

/** 3x3 の行列(行の順に 9 個) */
export type Homography = number[];

/**
 * 4 組の対応から、from を to へ写す射影を求める(h33 = 1 とした 8 元の連立方程式)。
 * 4 点がつぶれていて決まらなければ null
 */
export function solveHomography(from: ReadonlyArray<Point>, to: ReadonlyArray<Point>): Homography | null {
  const rows: number[][] = [];
  for (let i = 0; i < 4; i++) {
    const [x, y] = from[i];
    const [u, v] = to[i];
    rows.push([x, y, 1, 0, 0, 0, -u * x, -u * y, u]);
    rows.push([0, 0, 0, x, y, 1, -v * x, -v * y, v]);
  }
  // 部分ピボットのガウスの消去法
  for (let col = 0; col < 8; col++) {
    let pivot = col;
    for (let row = col + 1; row < 8; row++) {
      if (Math.abs(rows[row][col]) > Math.abs(rows[pivot][col])) pivot = row;
    }
    if (Math.abs(rows[pivot][col]) < 1e-12) return null;
    [rows[col], rows[pivot]] = [rows[pivot], rows[col]];
    for (let row = 0; row < 8; row++) {
      if (row === col) continue;
      const factor = rows[row][col] / rows[col][col];
      for (let k = col; k < 9; k++) rows[row][k] -= factor * rows[col][k];
    }
  }
  return [...rows.map((row, i) => row[8] / rows[i][i]), 1];
}

export function applyHomography(h: Homography, [x, y]: Point): Point {
  const w = h[6] * x + h[7] * y + h[8];
  return [(h[0] * x + h[1] * y + h[2]) / w, (h[3] * x + h[4] * y + h[5]) / w];
}

/** 上 → 右 → 下 → 左 が、画像の上で時計回りの凸な四角になっている(補正が決まる) */
export function isUsableAlignment(points: ReadonlyArray<Point>): boolean {
  return points.every((a, i) => {
    const b = points[(i + 1) % 4];
    const c = points[(i + 2) % 4];
    return (b[0] - a[0]) * (c[1] - b[1]) - (b[1] - a[1]) * (c[0] - b[0]) > 1e-6;
  });
}

/** 合わせたことのない写真の、最初の 4 点。写真の中央に、短い辺の 3 割の円の上・右・下・左を置く */
export function defaultAlignment(width: number, height: number): Array<Point> {
  const radius = Math.min(width, height) * 0.15;
  const rx = radius / width;
  const ry = radius / height;
  return [
    [0.5, 0.5 - ry],
    [0.5 + rx, 0.5],
    [0.5, 0.5 + ry],
    [0.5 - rx, 0.5],
  ];
}


/**
 * 手で合わせる的の形。4 点を別々に動かすと、輪が斜めから見た形(射影)に崩れて、一辺を合わせるとほかの辺が
 * 伸びたり飛び出したりする。そこで、次の二つに分けて持つ。
 *
 * - 的の縁(1 点の外)の楕円: 中心 center と、楕円の上の右の点・下の点への向き right・down(right と down は
 *   共役な半径)。一番大きい輪で合わせるので、手のぶれが内の輪では小さくなる
 * - 印刷の的の中心 middle: 楕円を単位円にした座標で持つ。斜めに撮ると、輪の中心は楕円の中心からずれる。
 *   楕円と本当の中心で、射影が一つに決まる(lib/photo/vision/target.ts の homographyFrom と同じ考え)
 *
 * 位置は元の写真の px。保存する 4 点は、API と同じ 7 点の外の上・右・下・左(ALIGNMENT_TARGET_POINTS)。
 */
/** 形の楕円の半径(的に対する割合)。的の縁 */
export const SHAPE_RADIUS = 0.5;

/** 十字線の端の、的の上の位置(的に対する割合)。上・右・下・左 */
const EDGE_POINTS: ReadonlyArray<Point> = [
  [0.5, 0.5 - SHAPE_RADIUS],
  [0.5 + SHAPE_RADIUS, 0.5],
  [0.5, 0.5 + SHAPE_RADIUS],
  [0.5 - SHAPE_RADIUS, 0.5],
];

export type AlignmentShape = {
  center: Point;
  right: Point;
  down: Point;
  middle: Point;
};

/**
 * 中心を楕円の中心から離せる上限(楕円を単位円にした座標)。60° 傾けて 80cm から撮っても 0.56 ほど。
 * 描く輪はどれも縁の内側なので、1 未満なら輪が双曲線に崩れることは無い
 */
export const MAX_MIDDLE_OFFSET = 0.6;

/** 楕円を単位円にした座標 → 写真の px */
function ellipseFrame({ center, right, down }: AlignmentShape): Mat3 {
  return [
    right[0],
    down[0],
    center[0],
    right[1],
    down[1],
    center[1],
    0,
    0,
    1,
  ];
}

/** 単位円を保つ射影(ローレンツ変換)のうち、0 を k へ写すもの */
function boostFromOrigin([kx, ky]: Point): Mat3 {
  const s = Math.hypot(kx, ky);
  if (s < 1e-9) return [1, 0, 0, 0, 1, 0, 0, 0, 1];
  const gamma = 1 / Math.sqrt(1 - s * s);
  const nx = kx / s;
  const ny = ky / s;
  return [
    1 + (gamma - 1) * nx * nx,
    (gamma - 1) * nx * ny,
    gamma * kx,
    (gamma - 1) * ny * nx,
    1 + (gamma - 1) * ny * ny,
    gamma * ky,
    gamma * kx,
    gamma * ky,
    gamma,
  ];
}

/** 写真の px で、印刷の中心の位置 */
export function middleOf(shape: AlignmentShape): Point {
  const { center, right, down, middle } = shape;
  return [
    center[0] + middle[0] * right[0] + middle[1] * down[0],
    center[1] + middle[0] * right[1] + middle[1] * down[1],
  ];
}

/**
 * 掴む上・右・下・左の点(写真の px)。十字線(的の縦と横の直径)の端。
 * 楕円の上の右の点・下の点とは別の所になる(斜めに撮ると、的の中心が楕円の中心からずれるため)
 */
export function handlesOf(shape: AlignmentShape): Array<Point> | null {
  const h = shapeHomography(shape);
  return h && EDGE_POINTS.map((point) => applyHomography(h, point));
}

/**
 * 的(的に対する割合)→ 写真の px の射影。楕円を的の縁に、middle を的の中心に写し、
 * 写真で中心の真上が的でも真上になるよう回す(自動の補正と同じ向きの決め方)
 */
export function shapeHomography(shape: AlignmentShape): Homography | null {
  const toImage = multiply(ellipseFrame(shape), boostFromOrigin(shape.middle));
  const toDisk = invert(toImage);
  if (!toDisk) return null;
  const [mx, my] = middleOf(shape);
  const scale = Math.hypot(...shape.right) + Math.hypot(...shape.down);
  const above = project(toDisk, mx, my - scale * 0.01);
  const angle = -Math.PI / 2 - Math.atan2(above[1], above[0]);
  const c = Math.cos(angle);
  const s = Math.sin(angle);
  // 的 → 回した単位円 → 単位円 → 写真
  const fromTarget: Mat3 = [
    1 / SHAPE_RADIUS,
    0,
    -0.5 / SHAPE_RADIUS,
    0,
    1 / SHAPE_RADIUS,
    -0.5 / SHAPE_RADIUS,
    0,
    0,
    1,
  ];
  const unrotate: Mat3 = [
    c,
    s,
    0,
    -s,
    c,
    0,
    0,
    0,
    1,
  ];
  const h = multiplyAll(toImage, unrotate, fromTarget);
  return h.map((value) => value / h[8]);
}

/** 保存する 4 点(元の写真の幅・高さに対する割合) */
export function shapeToPoints(shape: AlignmentShape, width: number, height: number): Array<Point> | null {
  const h = shapeHomography(shape);
  if (!h) return null;
  return ALIGNMENT_TARGET_POINTS.map((point) => {
    const [x, y] = applyHomography(h, point);
    return [x / width, y / height];
  });
}

/** 2x2 の対称な正定値行列 [a b; b c] の平方根 */
function sqrtSymmetric(a: number, b: number, c: number): [number, number, number] {
  const root = Math.sqrt(a * c - b * b);
  const t = Math.sqrt(a + c + 2 * root);
  return [(a + root) / t, b / t, (c + root) / t];
}

/** 4 点(元の写真の幅・高さに対する割合)から形を作る。決まらなければ null */
export function shapeFromPoints(points: ReadonlyArray<Point>, width: number, height: number): AlignmentShape | null {
  if (!isUsableAlignment(points)) return null;
  const px = points.map(([x, y]): Point => [x * width, y * height]);
  const h = solveHomography(ALIGNMENT_TARGET_POINTS, px);
  return h && shapeFromHomography(h);
}

/** 的(的に対する割合)→ 写真の px の射影から形を作る。決まらなければ null */
function shapeFromHomography(h: Homography): AlignmentShape | null {
  const inverse = invert(h);
  if (!inverse) return null;
  // 的の縁 (x-0.5)²+(y-0.5)²=r² を、写真の上の二次曲線にする(C' = H⁻ᵀ C H⁻¹)
  const r = SHAPE_RADIUS;
  const circle: Mat3 = [
    1,
    0,
    -0.5,
    0,
    1,
    -0.5,
    -0.5,
    -0.5,
    0.5 - r * r,
  ];
  const transposed: Mat3 = [
    inverse[0],
    inverse[3],
    inverse[6],
    inverse[1],
    inverse[4],
    inverse[7],
    inverse[2],
    inverse[5],
    inverse[8],
  ];
  const conic = multiplyAll(transposed, circle, inverse);
  const [a, b, d, , c, e, , , f] = conic;
  const det = a * c - b * b;
  if (det <= 0) return null;
  const cx = (b * e - c * d) / det;
  const cy = (b * d - a * e) / det;
  const k = a * cx * cx + 2 * b * cx * cy + c * cy * cy - f;
  if (!(k / a > 0)) return null;
  // 楕円 (x-c)ᵀ Q (x-c) = 1 の Q = conic / k。right・down は Q^(-1/2) の列(回さない向き)
  const qa = a / k;
  const qb = b / k;
  const qc = c / k;
  const qdet = qa * qc - qb * qb;
  const [sa, sb, sc] = sqrtSymmetric(qc / qdet, -qb / qdet, qa / qdet);
  const right: Point = [sa, sb];
  const down: Point = [sb, sc];
  const [mx, my] = applyHomography(h, [0.5, 0.5]);
  // middle = [right down]⁻¹ (印刷の中心 - 楕円の中心)
  const frameDet = sa * sc - sb * sb;
  const dx = mx - cx;
  const dy = my - cy;
  const middle: Point = [(sc * dx - sb * dy) / frameDet, (sa * dy - sb * dx) / frameDet];
  return { center: [cx, cy], right, down, middle: clampMiddle(middle) };
}

function clampMiddle([x, y]: Point): Point {
  const length = Math.hypot(x, y);
  return length <= MAX_MIDDLE_OFFSET ? [x, y] : [(x / length) * MAX_MIDDLE_OFFSET, (y / length) * MAX_MIDDLE_OFFSET];
}

/**
 * 上・右・下・左の一つを delta だけ動かす。点は十字線から外れず、印刷の中心は写真の上で動かない。
 *
 * - 上・下: 十字線の縦は写真でも縦(shapeHomography の向きの決め方)なので、縦にだけ動く。ほかの点は残る
 * - 右・左: 指に付いて動く。上下に動かすと十字線の横が中心を軸に傾き、向かいの点も中心からの長さを保って回る
 */
export function stretchShape(shape: AlignmentShape, index: number, [dx, dy]: Point): AlignmentShape {
  const handles = handlesOf(shape);
  if (!handles) return shape;
  const middle = middleOf(shape);
  const arms = handles.map(([x, y]): Point => [x - middle[0], y - middle[1]]);
  const opposite = (index + 2) % 4;
  const oppositeLength = Math.hypot(...arms[opposite]);
  let direction: Point;
  let length: number;
  if (index === 0 || index === 2) {
    const sign = index === 0 ? -1 : 1;
    direction = [0, sign];
    length = (arms[index][1] + dy) * sign;
  } else {
    const sign = index === 3 ? -1 : 1;
    // 中心の向こうへ越えない・縦に近づかない(45° まで)
    const x = Math.max(1, (arms[index][0] + dx) * sign);
    const y = Math.max(-x, Math.min(x, arms[index][1] + dy));
    length = Math.hypot(x, y);
    direction = [(x * sign) / length, y / length];
  }
  // 向かい合う点の長さの差 / 和は、印刷の中心と楕円の中心のずれ(単位円の座標)の、その向きの成分。
  // 縦・横を合わせたずれが MAX_MIDDLE_OFFSET を超えない所で止める
  const [a, b] = [arms[(index + 1) % 4], arms[(index + 3) % 4]].map((arm) => Math.hypot(...arm));
  const limit = Math.sqrt(Math.max(0, MAX_MIDDLE_OFFSET ** 2 - ((a - b) / (a + b)) ** 2));
  const ratio = (1 + limit) / (1 - limit);
  length = Math.max(oppositeLength / ratio, Math.min(oppositeLength * ratio, length));
  arms[index] = [direction[0] * length, direction[1] * length];
  arms[opposite] = [-direction[0] * oppositeLength, -direction[1] * oppositeLength];
  const h = solveHomography(
    EDGE_POINTS,
    arms.map(([x, y]): Point => [middle[0] + x, middle[1] + y]),
  );
  return (h && shapeFromHomography(h)) ?? shape;
}

/** 全体を delta だけ動かす */
export function translateShape(shape: AlignmentShape, [dx, dy]: Point): AlignmentShape {
  return { ...shape, center: [shape.center[0] + dx, shape.center[1] + dy] };
}

/** 印刷の中心を、写真の px の [x, y] へ動かす。楕円は動かさない */
export function moveMiddle(shape: AlignmentShape, [x, y]: Point): AlignmentShape {
  const [sa, sb] = shape.right;
  const [sc, sd] = shape.down;
  const det = sa * sd - sc * sb;
  if (Math.abs(det) < 1e-9) return shape;
  const dx = x - shape.center[0];
  const dy = y - shape.center[1];
  return { ...shape, middle: clampMiddle([(sd * dx - sc * dy) / det, (sa * dy - sb * dx) / det]) };
}

/** 楕円がつぶれていない(右と下の向きが時計回りに開いている) */
export function isUsableShape({ right, down }: AlignmentShape): boolean {
  const cross = right[0] * down[1] - right[1] * down[0];
  return cross > 1e-6 * (Math.hypot(...right) * Math.hypot(...down));
}

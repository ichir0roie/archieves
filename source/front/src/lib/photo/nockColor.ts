/**
 * 矢の写真から、ノックの色を測る(矢の色の登録の画面、NockColorRegistration)。
 *
 * 押した所のまわりの小さな四角の画素から色を取る。ノックの縁には軸・羽根・背景・帯が混じるので、
 * 押した所の真ん中の明るく鮮やかな画素の色相を基準にし、それに近い色相の画素のうち、鮮やかな方の
 * 半分だけを平均する。ノックが小さく写ると四角に帯や羽根の鮮やかな色が入り、色相を問わずに
 * 平均すると色相がずれる(赤のノックが紫に寄るなど)。色相の最頻値・中央値を基準にしても、
 * 帯の画素の方が多いと帯の色になるので使わない。
 * 何本かの矢のノックを押してもらい、それらを平均して登録の色にする。測った色は写真の処理が
 * 探す色の幅に直す(lib/photo/vision/arrows.ts の nockRanges)。
 */

export type Rgb = { r: number; g: number; b: number };

/** 色を測る画像の長辺(px)。押した所の色だけを使うので、元の写真の大きさは要らない */
export const SAMPLE_IMAGE_MAX_PX = 1600;
/** 押した所から取る四角の半分の幅(画像の長辺に対する割合)。ノックが写る大きさの半分ほど */
const PATCH_RATIO = 0.004;
/** 押した所の四角の半分の幅(画面の px)。拡大して押したときは、画面でこれより広い所を取らない */
const PATCH_SCREEN_PX = 6;
/** 基準の色相を取る、押した所の真ん中の四角の半分の幅(px) */
const CENTER_HALF = 1;
/** 基準の色相からこれより離れた画素は、ノックでないとみなす(度) */
const HUE_TOLERANCE_DEG = 15;
/** これより彩度の低い画素は色相が定まらないので、色相で選ばない */
const MIN_HUE_SATURATION = 0.25;
/** 色相で選んだ画素がこれより少なければ、選ばずに四角の全部から平均する */
const MIN_HUE_PIXELS = 4;

function saturation({ r, g, b }: Rgb): number {
  const max = Math.max(r, g, b);
  return max === 0 ? 0 : (max - Math.min(r, g, b)) / max;
}

function chroma({ r, g, b }: Rgb): number {
  return Math.max(r, g, b) - Math.min(r, g, b);
}

/** 色相(0〜360 度) */
function hue({ r, g, b }: Rgb): number {
  const max = Math.max(r, g, b);
  const d = max - Math.min(r, g, b);
  if (d === 0) return 0;
  const h = max === r ? (g - b) / d : max === g ? (b - r) / d + 2 : (r - g) / d + 4;
  return (h * 60 + 360) % 360;
}

function hueGap(a: number, b: number): number {
  const d = Math.abs(a - b) % 360;
  return Math.min(d, 360 - d);
}

/** 色相の平均。赤は 0 度と 360 度をまたぐので、円の上で平均する */
function meanHue(colors: ReadonlyArray<Rgb>): number {
  const x = colors.reduce((total, color) => total + Math.cos((hue(color) * Math.PI) / 180), 0);
  const y = colors.reduce((total, color) => total + Math.sin((hue(color) * Math.PI) / 180), 0);
  return ((Math.atan2(y, x) * 180) / Math.PI + 360) % 360;
}

function collectPixels(image: ImageData, x: number, y: number, half: number): Array<Rgb> {
  const pixels: Array<Rgb> = [];
  for (let py = Math.round(y) - half; py <= Math.round(y) + half; py++) {
    for (let px = Math.round(x) - half; px <= Math.round(x) + half; px++) {
      if (px < 0 || py < 0 || px >= image.width || py >= image.height) continue;
      const i = (py * image.width + px) * 4;
      pixels.push({
        r: image.data[i],
        g: image.data[i + 1],
        b: image.data[i + 2],
      });
    }
  }
  return pixels;
}

/**
 * 画像の (x, y)(px)のまわりの色。四角が画像の外なら null。
 * imagePxPerScreenPx は、画面の 1px に写る画像の px(拡大するほど小さい)。渡せば、四角を画面で
 * PATCH_SCREEN_PX より広くしない(拡大して小さなノックを押したとき、まわりの帯や羽根を拾わない)
 */
export function sampleColor(image: ImageData, x: number, y: number, imagePxPerScreenPx?: number): Rgb | null {
  const byImage = Math.max(2, Math.round(Math.max(image.width, image.height) * PATCH_RATIO));
  const half =
    imagePxPerScreenPx === undefined
      ? byImage
      : Math.max(2, Math.min(byImage, Math.round(PATCH_SCREEN_PX * imagePxPerScreenPx)));
  const pixels = collectPixels(image, x, y, half);
  if (pixels.length === 0) return null;
  const center = collectPixels(image, x, y, CENTER_HALF).sort((a, b) => chroma(b) - chroma(a));
  const centerHue = meanHue(center.slice(0, Math.max(1, Math.ceil(center.length / 2))));
  const near = pixels.filter(
    (color) => saturation(color) >= MIN_HUE_SATURATION && hueGap(hue(color), centerHue) <= HUE_TOLERANCE_DEG,
  );
  // 押した所が軸・背景などの色の薄い所だと、色相で選べる画素がほとんど残らない
  const pool = near.length >= MIN_HUE_PIXELS ? near : pixels;
  const vivid = [...pool]
    .sort((a, b) => saturation(b) - saturation(a))
    .slice(0, Math.max(1, Math.ceil(pool.length / 2)));
  return averageColor(vivid);
}

export function averageColor(colors: ReadonlyArray<Rgb>): Rgb {
  const sum = colors.reduce(
    (total, color) => ({
      r: total.r + color.r,
      g: total.g + color.g,
      b: total.b + color.b,
    }),
    {
      r: 0,
      g: 0,
      b: 0,
    },
  );
  const n = Math.max(1, colors.length);
  return {
    r: Math.round(sum.r / n),
    g: Math.round(sum.g / n),
    b: Math.round(sum.b / n),
  };
}

/** #rrggbb(小文字)。API が受けるノックの色の形 */
export function toHex({ r, g, b }: Rgb): string {
  return `#${[r, g, b].map((value) => value.toString(16).padStart(2, "0")).join("")}`;
}

/** 写真のファイルを、色を測るための画素にする(向きは EXIF のとおりに直る) */
export async function loadSampleImage(file: Blob): Promise<ImageData> {
  const bitmap = await createImageBitmap(file, { imageOrientation: "from-image" });
  try {
    const scale = Math.min(1, SAMPLE_IMAGE_MAX_PX / Math.max(bitmap.width, bitmap.height));
    const canvas = document.createElement("canvas");
    canvas.width = Math.max(1, Math.round(bitmap.width * scale));
    canvas.height = Math.max(1, Math.round(bitmap.height * scale));
    const context = canvas.getContext("2d", { willReadFrequently: true });
    if (!context) throw new Error("canvas 2d is unavailable");
    context.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
    return context.getImageData(0, 0, canvas.width, canvas.height);
  } finally {
    bitmap.close();
  }
}

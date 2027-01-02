import { readFileSync, writeFileSync } from "node:fs";
import path from "node:path";
import { expect, test } from "@playwright/test";
import { sampleColor } from "@/lib/photo/nockColor";
import { analyzePixels, type AnalyzeOptions } from "@/lib/photo/vision/analyze";
import { findSegments } from "@/lib/photo/vision/arrows";
import { rgbToGray, type RgbImage } from "@/lib/photo/vision/image";
import { loadSample, toPhoto, trueAlignment, type SampleName } from "./photoSamples";

// Android(source/android/core の vision)が Web と同じ結果を出すかを確かめるデータ(source/testdata/photos.json)が、
// 今の処理のままか。画面は開かない(Node で処理だけを回す)。処理を変えたら、
// UPDATE_TESTDATA=1 npx playwright test photos-testdata で書き直し、Android の方も同じに直す

const FILE = path.join(__dirname, "..", "..", "testdata", "photos.json");
/**
 * 数の食い違いを許す幅。sin・exp などの最後の桁は Node のバージョンで変わりうるので、ぴったりは求めない。
 * 処理を変えたときの違いは、これよりずっと大きい
 */
const TOLERANCE = 1e-9;

const PHOTOS: SampleName[] = [
  "four-arrows",
  "no-arrows",
  "two-nock-colors",
  "two-arrows",
  "blue-background",
  "no-target",
  "gold-on-red",
  "radiating",
  "lookalikes",
  "grayscale",
];

/** 写真に足す、決まった乱数の濃淡(Android のテストも同じ式で足す) */
type Noise = { seed: number; amplitude: number };

const NOISES: Array<[SampleName, Noise]> = [
  ["four-arrows", { seed: 1, amplitude: 6 }],
  ["radiating", { seed: 2, amplitude: 14 }],
  ["lookalikes", { seed: 3, amplitude: 25 }],
];

type Case = {
  photo: SampleName;
  noise?: Noise;
  /** 向きを直したあとの元の写真の幅。写真より大きければ、縮めて読み込んだものとして扱う */
  originalWidth?: number;
  options?: Partial<AnalyzeOptions>;
};

const CASES: Case[] = [
  ...PHOTOS.map((photo): Case => ({ photo })),
  // ノックの色(有彩色・色相が 0 をまたぐ赤・無彩色)
  { photo: "two-nock-colors", options: { nockColor: "#3cff28" } },
  { photo: "two-nock-colors", options: { nockColor: "#ff7800" } },
  { photo: "four-arrows", options: { nockColor: "#e02020" } },
  { photo: "two-arrows", options: { nockColor: "#f5f5f5" } },
  // 羽根の色
  { photo: "two-arrows", options: { fletchColor: "white" } },
  { photo: "two-arrows", options: { fletchColor: "orange" } },
  // 手で合わせた 4 点
  { photo: "grayscale", options: { alignment: trueAlignment() } },
  { photo: "four-arrows", options: { alignment: trueAlignment(), nockColor: "#3cff28" } },
  // 大きい的・縮めて読み込んだ写真
  { photo: "four-arrows", options: { targetDiameterCm: 122 } },
  { photo: "four-arrows", originalWidth: 2400 },
  // 描いた写真は色が平らで、線分の検出・色の境目の計算の細かい所を通らないので、濃淡を足したものも比べる
  ...NOISES.map(([photo, noise]): Case => ({ photo, noise })),
  { photo: "two-nock-colors", noise: NOISES[0][1], options: { nockColor: "#3cff28", fletchColor: "white" } },
];

/** ノックの色を測る所(two-nock-colors の写真の px)。ノックは刺さった点から (70, 230) px 先 */
const NOCK_POINTS: Array<[number, number]> = [
  [0.5, 0.5],
  [0.42, 0.6],
  [0.62, 0.45],
  [0.55, 0.7],
];

/** 画素ごとに、線形合同法の乱数で -amplitude〜amplitude を足す */
function withNoise(image: RgbImage, { seed, amplitude }: Noise): RgbImage {
  const data = new Uint8Array(image.data.length);
  let state = seed | 0;
  for (let i = 0; i < data.length; i++) {
    state = (Math.imul(state, 1664525) + 1013904223) | 0;
    const delta = ((state >>> 16) % (2 * amplitude + 1)) - amplitude;
    data[i] = Math.min(255, Math.max(0, image.data[i] + delta));
  }
  return { ...image, data };
}

/** 表示の画像の、チャンネルごとの画素の和(画像をそのまま書くと大きいので、和で比べる) */
function channelSums(rgba: Uint8ClampedArray): [number, number, number] {
  const sums: [number, number, number] = [0, 0, 0];
  for (let i = 0; i < rgba.length; i += 4) {
    sums[0] += rgba[i];
    sums[1] += rgba[i + 1];
    sums[2] += rgba[i + 2];
  }
  return sums;
}

async function build() {
  const images = new Map<SampleName, RgbImage>();
  for (const photo of PHOTOS) images.set(photo, await loadSample(photo));
  const imageOf = (photo: SampleName, noise: Noise | undefined) => {
    const image = images.get(photo) as RgbImage;
    return noise ? withNoise(image, noise) : image;
  };

  // 線分(LSD)は、食い違ったときにどの段で違うかを分けるために、数と座標の和を残す
  const segments = [...PHOTOS.map((photo): [SampleName, Noise | undefined] => [photo, undefined]), ...NOISES].map(
    ([photo, noise]) => {
      const image = imageOf(photo, noise);
      const found = findSegments(rgbToGray(image), image.width, image.height);
      return {
        photo,
        noise: noise ?? null,
        count: found.length / 4,
        sum: found.reduce((total, value) => total + value, 0),
      };
    },
  );

  const analyses = CASES.map(({ photo, noise, originalWidth, options }) => {
    const image = imageOf(photo, noise);
    const full: AnalyzeOptions = {
      nockColor: null,
      fletchColor: null,
      alignment: null,
      targetDiameterCm: null,
      ...options,
    };
    const width = originalWidth ?? image.width;
    const result = analyzePixels(image, width, full);
    return {
      photo,
      noise: noise ?? null,
      originalWidth: width,
      options: full,
      rectified: result.rectified,
      homography: result.rectified ? result.homography : null,
      estimates: result.rectified ? result.estimates : [],
      displaySums: result.rectified ? channelSums(result.display) : null,
    };
  });

  const nockImage = images.get("two-nock-colors") as RgbImage;
  const rgba = new Uint8ClampedArray(nockImage.width * nockImage.height * 4);
  for (let i = 0, p = 0; p < nockImage.data.length; i += 4, p += 3) {
    rgba.set(nockImage.data.subarray(p, p + 3), i);
    rgba[i + 3] = 255;
  }
  const imageData = { width: nockImage.width, height: nockImage.height, data: rgba } as ImageData;
  const spots: Array<[number, number]> = [
    ...NOCK_POINTS.map(([x, y]): [number, number] => {
      const [px, py] = toPhoto(x, y);
      return [px + 70, py + 230];
    }),
    // 的の金の上・写真の角・写真の外
    toPhoto(0.5, 0.45),
    [1, 2],
    [-40, -40],
  ];
  const nockSamples = spots.flatMap(([x, y]) =>
    [null, 0.25].map((imagePxPerScreenPx) => ({
      photo: "two-nock-colors",
      x,
      y,
      imagePxPerScreenPx,
      color: sampleColor(imageData, x, y, imagePxPerScreenPx ?? undefined),
    })),
  );

  return { segments, analyses, nockSamples };
}

/** 1 行に 1 件ずつ書く(差分を読みやすく) */
function format(data: Awaited<ReturnType<typeof build>>): string {
  const sections = Object.entries(data).map(
    ([key, rows]) => `  ${JSON.stringify(key)}: [\n${rows.map((row) => `    ${JSON.stringify(row)}`).join(",\n")}\n  ]`,
  );
  return `{\n${sections.join(",\n")}\n}\n`;
}

function expectClose(actual: unknown, expected: unknown, where: string) {
  if (typeof expected === "number" && typeof actual === "number") {
    expect(Math.abs(actual - expected), where).toBeLessThanOrEqual(TOLERANCE * Math.max(1, Math.abs(expected)));
  } else if (Array.isArray(expected) && Array.isArray(actual)) {
    expect(actual.length, where).toBe(expected.length);
    expected.forEach((value, i) => expectClose(actual[i], value, `${where}[${i}]`));
  } else if (expected !== null && actual !== null && typeof expected === "object" && typeof actual === "object") {
    expect(Object.keys(actual), where).toEqual(Object.keys(expected));
    for (const [key, value] of Object.entries(expected)) {
      expectClose((actual as Record<string, unknown>)[key], value, `${where}.${key}`);
    }
  } else {
    expect(actual, where).toEqual(expected);
  }
}

test("the photo analysis cases shared with the Android app match the analyzer", async () => {
  // 写真を 1 枚ずつ何度も処理するので、ふつうのテストより長くかかる
  test.slow();
  const text = format(await build());
  if (process.env.UPDATE_TESTDATA) writeFileSync(FILE, text, "utf-8");
  expectClose(JSON.parse(text), JSON.parse(readFileSync(FILE, "utf-8")), "photos");
});

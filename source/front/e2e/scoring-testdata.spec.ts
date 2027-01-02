import { readFileSync, writeFileSync } from "node:fs";
import path from "node:path";
import { expect, test } from "@playwright/test";
import { scoreAtPosition, zoneRadiusRatio } from "@/lib/score/scoreFunctions";
import { DEFAULT_ARROW_DIAMETER_MM, TARGET_TYPES } from "@/lib/score/scoreConfig";

// Android(source/android/core)と同じ点数になるかを確かめるデータ(source/testdata/scoring.json)が、
// 今の決まりのままか。画面は開かない。決まりを変えたら、
// UPDATE_TESTDATA=1 npx playwright test scoring-testdata で書き直し、Android の方も同じに直す

const FILE = path.join(__dirname, "..", "..", "testdata", "scoring.json");
/** 帯の線からのずれ(的の直径に対する割合)。計算の誤差より大きく、点数には効く */
const OFFSETS = [-1e-6, 1e-6];
/** 中心から見た向き。軸の上と斜め */
const ANGLES = [0, 0.7, 2.5, 4.1];

function cases() {
  const result = [];
  for (const { sizeCm } of TARGET_TYPES) {
    const arrowRatio = DEFAULT_ARROW_DIAMETER_MM / (sizeCm * 10);
    for (const allIn of [false, true]) {
      for (const innerTen of [false, true]) {
        const rules = { arrowRatio, allIn, innerTen };
        const at = (x: number, y: number) => ({ x, y, ...rules, score: scoreAtPosition(x, y, rules) });
        result.push(at(0.5, 0.5));
        for (let ring = 1; ring <= 11; ring++) {
          // 矢の縁が、ちょうど帯の線に来る中心からの距離
          const line = zoneRadiusRatio(ring) / 2 + (allIn ? -1 : 1) * (arrowRatio / 2);
          for (const [i, offset] of OFFSETS.entries()) {
            const angle = ANGLES[(ring + i) % ANGLES.length];
            const distance = line + offset;
            result.push(at(0.5 + distance * Math.cos(angle), 0.5 + distance * Math.sin(angle)));
          }
        }
      }
    }
  }
  return result;
}

test("the scoring cases shared with the Android app match the rules", () => {
  const text = `[\n${cases()
    .map((c) => `  ${JSON.stringify(c)}`)
    .join(",\n")}\n]\n`;
  if (process.env.UPDATE_TESTDATA) writeFileSync(FILE, text, "utf-8");
  expect(JSON.parse(text)).toEqual(JSON.parse(readFileSync(FILE, "utf-8")));
});

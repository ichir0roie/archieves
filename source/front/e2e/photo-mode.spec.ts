import { readFileSync } from "node:fs";
import { expect, test, type Page } from "@playwright/test";
import { ensureRegistered } from "./ensureRegistered";
import { registerNockColor } from "./nockColor";
import { samplePath } from "./photoSamples";
import { finishSheet, recordedArrows, ringButton } from "./scoreEntry";

// 写真モード: エンドごとに写真を撮ると、その場でブラウザが処理して(的の補正と矢の推測)推測した矢を入れて
// 点数を出す。写真を重ねた的の上で直して、次のエンドを撮る。写真は端末に置き、ゲームを終了したあとに
// 撮った順に API へ送る(テスト用の API は手元の置き場)

const ROUTE_TIMEOUT = 15_000;
const PROCESS_TIMEOUT = 30_000;

test.beforeEach(async ({ page }) => {
  await ensureRegistered(page);
});

/**
 * 帯ごとに一本ずつ、向きを変えて矢を入れる。エンドが満ちたあとは矢の近くを押すといちばん近い矢を掴むので、
 * あとで狙った矢を掴めるよう、入れた矢どうしが掴める距離より離れるように帯を一つおきの向きに散らす
 */
async function shootSpread(page: Page, labels: Array<string>) {
  const angles = [0, Math.PI, Math.PI / 2, -Math.PI / 2, Math.PI / 4, (Math.PI * 5) / 4];
  for (const [index, label] of labels.entries()) {
    const point = Number(label);
    const button = ringButton(page, label);
    await expect(button).toBeEnabled();
    const face = await ringButton(page, "1").boundingBox();
    const outer = await button.boundingBox();
    const inner = await ringButton(page, point === 10 ? "X" : String(point + 1)).boundingBox();
    if (!face || !outer || !inner) throw new Error("ring not laid out");
    // 帯の幅の真ん中
    const radius = (outer.width + inner.width) / 4;
    const angle = angles[index % angles.length];
    const before = await recordedArrows(page).count();
    await page.mouse.click(
      face.x + face.width / 2 + radius * Math.cos(angle),
      face.y + face.height / 2 + radius * Math.sin(angle),
    );
    await expect(recordedArrows(page)).toHaveCount(before + 1, { timeout: 10_000 });
  }
}

/** ブラウザで描いた的の JPEG(矢は無い) */
async function targetJpeg(page: Page): Promise<Buffer> {
  const dataUrl = await page.evaluate(() => {
    const canvas = document.createElement("canvas");
    canvas.width = 600;
    canvas.height = 800;
    const context = canvas.getContext("2d");
    if (!context) throw new Error("no canvas");
    context.fillStyle = "#789070";
    context.fillRect(0, 0, 600, 800);
    for (const [radius, color] of [
      [250, "#fafafa"],
      [200, "#141414"],
      [150, "#2878e6"],
      [100, "#e62828"],
      [50, "#ffd700"],
    ] as const) {
      context.fillStyle = color;
      context.beginPath();
      context.arc(300, 400, radius, 0, Math.PI * 2);
      context.fill();
    }
    return canvas.toDataURL("image/jpeg", 0.9);
  });
  return Buffer.from(dataUrl.split(",")[1], "base64");
}

async function startPhotoGame(page: Page) {
  await page.goto("/game/setup");
  await page.getByLabel("1エンドの矢数").fill("6");
  await page.getByLabel("エンド数").fill("2");
  await page.getByLabel("ラウンド数").fill("1");
  await page.getByRole("group", { name: "入れ方" }).getByRole("button", { name: "写真" }).click();
  // 写真モードは、ノックの色を登録するまで始められない
  await registerNockColor(page);
  await page.getByRole("button", { name: "ゲーム開始" }).click();
  await expect(page).toHaveURL(/\/game\/score-card$/, { timeout: ROUTE_TIMEOUT });
  await expect(page.locator(".PhotoCaptureInput")).toBeVisible({ timeout: ROUTE_TIMEOUT });
}

/** 緑のノックの矢が 4 本刺さった的の写真(e2e/photoSamples.ts の four-arrows) */
function fourArrowsPng(): Buffer {
  return readFileSync(samplePath("four-arrows"));
}

/** 置き場への送り(元の写真・表示の画像)。手元の置き場では、送る先のキーを道に載せる */
const FILE_UPLOAD = /\/photos\/\d+\/file(\?|$)/;
/** 写真の受け付け・結果の書き込み */
const PHOTO_START = /\/ends\/\d+\/photo$/;
const PHOTO_ANALYSIS = /\/photos\/\d+\/analysis$/;

/** 写真の結果を書き終えるのを待つ */
function analysisSaved(page: Page) {
  return page.waitForResponse((r) => r.request().method() === "PUT" && PHOTO_ANALYSIS.test(r.url()));
}

/** 的を手で合わせる 4 つの丸が十字線の端に乗っているのを確かめ、丸の位置(上・右・下・左)を返す */
async function expectHandlesOnCrosshair(page: Page): Promise<number[][]> {
  const { ends, handles } = await page.locator(".PhotoAlignment svg").evaluate((svg) => ({
    // 縦(上・下)・横(左・右)の順に描いてある
    ends: [...(svg.querySelector(".alignment-crosshair")?.getAttribute("d") ?? "").matchAll(/(-?[\d.]+),(-?[\d.]+)/g)].map(
      (match) => [Number(match[1]), Number(match[2])],
    ),
    handles: [...svg.querySelectorAll("circle.alignment-handle")].map((circle) => [
      Number(circle.getAttribute("cx")),
      Number(circle.getAttribute("cy")),
    ]),
  }));
  expect(ends).toHaveLength(4);
  const [top, bottom, left, right] = ends;
  [top, right, bottom, left].forEach(([x, y], i) => {
    expect(Math.hypot(handles[i][0] - x, handles[i][1] - y)).toBeLessThan(0.2);
  });
  return handles;
}

/** カメラの入力。撮ったあとに入力の部品が替わっても受け取れるよう、記入画面の枠に一つだけ置く */
function camera(page: Page) {
  return page.locator("input.PhotoCameraInput");
}

async function takePhoto(page: Page) {
  await camera(page).setInputFiles({
    name: "end.jpg",
    mimeType: "image/jpeg",
    buffer: await targetJpeg(page),
  });
}

async function takeFourArrowsPhoto(page: Page) {
  await camera(page).setInputFiles({
    name: "end.png",
    mimeType: "image/png",
    buffer: fourArrowsPng(),
  });
}

test("a photo over the size limit is refused when taken and is not sent", async ({ page }) => {
  await startPhotoGame(page);
  const started: string[] = [];
  page.on("request", (request) => {
    if (/\/ends\/\d+\/photo$/.test(request.url())) started.push(request.url());
  });

  // JPEG はそのまま送るので、中身を読まずに大きさだけで断る(lib/photo/photoStore.ts の PHOTO_MAX_BYTES)
  await camera(page).setInputFiles({
    name: "huge.jpg",
    mimeType: "image/jpeg",
    buffer: Buffer.alloc(30 * 1024 * 1024 + 1),
  });

  await expect(page.getByText("写真が大きすぎます。撮り直してください")).toBeVisible();
  await expect(page.locator(".PhotoEmpty")).toBeVisible();
  expect(started).toEqual([]);
});

test("the arrows are entered on the target right after the photo, fixed there and listed with the game", async ({
  page,
}) => {
  page.on("dialog", (dialog) => dialog.accept());
  // 撮っている間は送らない
  const sentWhileShooting: string[] = [];
  const onRequest = (request: { url: () => string }) => {
    if (PHOTO_START.test(request.url()) || FILE_UPLOAD.test(request.url())) sentWhileShooting.push(request.url());
  };
  page.on("request", onRequest);
  await startPhotoGame(page);

  // 写真を撮るまでは、撮るボタンだけ
  await expect(page.locator(".PhotoPhaseBadge")).toHaveText("撮影");
  await expect(page.locator(".PhotoEmpty")).toBeVisible();
  await takePhoto(page);

  // 推測し終えたら、写真を重ねた的に替わる(描いた的には矢が無いので、矢は入らない)
  await expect(page.locator(".TargetCircleInput .TargetFace")).toBeVisible({ timeout: PROCESS_TIMEOUT });
  await expect(page.locator(".PhotoCaptureBar .PhotoStatus")).toContainText("矢を見つけられませんでした");
  await expect(recordedArrows(page)).toHaveCount(0);
  // 的に重ねるのは、補正した荒い画像(端末に置いたもの)
  await expect(page.locator(".TargetPhoto")).toHaveAttribute("src", /^blob:/);
  await page.locator(".TargetPhotoThumb").click();
  await expect(page.locator(".PhotoViewer img")).toBeVisible();
  await page.locator(".PhotoViewerClose").click();
  await expect(page.locator(".PhotoViewer")).toHaveCount(0);

  // 的を手で合わせ直す: 元の写真に 4 点と輪が出て、点を動かして保存すると補正し直す
  await page.locator(".TargetAlignButton").click();
  const handles = page.locator(".PhotoAlignment svg circle.alignment-handle");
  await expect(handles).toHaveCount(4);
  const before = await expectHandlesOnCrosshair(page);
  const handle = await handles.first().boundingBox();
  if (!handle) throw new Error("alignment handle not laid out");
  await page.mouse.move(handle.x + handle.width / 2, handle.y + handle.height / 2);
  await page.mouse.down();
  await page.mouse.move(handle.x + handle.width / 2, handle.y + handle.height / 2 - 10, { steps: 4 });
  await page.mouse.up();
  // 動かした点だけが動き、ほかの三点は残る
  const after = await expectHandlesOnCrosshair(page);
  expect(after[0][1]).toBeCloseTo(before[0][1] - 10, 0);
  expect(after.slice(1)).toEqual(before.slice(1));
  // 端末の元の写真をブラウザで処理し直す(送るのは終了したあと)
  await page.locator(".PhotoAlignmentSave").click();
  await expect(page.locator(".PhotoAlignment")).toHaveCount(0, { timeout: PROCESS_TIMEOUT });

  await shootSpread(page, ["10", "9", "8", "7", "6", "5"]);
  await expect(recordedArrows(page).first()).toHaveText("10");

  // 満ちたエンドでは、矢の近くを押して引きずると、その矢を動かす(外へ動かして点を下げる)。
  // いちばん高い 10 の矢が最初の印
  const mark = await page.locator(".TargetFace .arrow-mark").first().boundingBox();
  if (!mark) throw new Error("arrow mark not laid out");
  const x = mark.x + mark.width / 2;
  const y = mark.y + mark.height / 2;
  await page.mouse.move(x, y);
  await page.mouse.down();
  await page.mouse.move(x + 150, y + 150, { steps: 6 });
  await page.mouse.up();
  await expect(recordedArrows(page)).toHaveCount(6);
  await expect(recordedArrows(page).filter({ hasText: "10" })).toHaveCount(0);

  expect(sentWhileShooting).toEqual([]);
  page.off("request", onRequest);

  // 終了したら、撮った写真を送る。送っている間は、画面を閉じないよう知らせる
  const uploaded = analysisSaved(page);
  const saved = await finishSheet(page);
  expect((await uploaded).status()).toBe(200);
  await expect(page.locator(".PhotoUploadStatus")).toHaveCount(0);

  // スコアの画面から、元の写真の一覧と、写真を見ての補正へ行ける
  await page.locator(".GamePhotosLink").click();
  await expect(page).toHaveURL(new RegExp(`/score-view/photos\\?gameId=${saved.id}$`), {
    timeout: ROUTE_TIMEOUT,
  });
  await expect(page.locator(".GamePhoto")).toHaveCount(1);
  await expect(page.locator(".GamePhoto")).toContainText("ラウンド 1 エンド 1");
  await expect(page.locator(".GamePhoto img")).toBeVisible();

  // スコアの画面から、写真を見ての補正で開き直せる
  await page.goBack();
  await page.locator(".ReviewWithPhotosButton").click();
  await expect(page).toHaveURL(/\/game\/score-card$/, { timeout: ROUTE_TIMEOUT });
  await expect(page.locator(".PhotoPhaseBadge")).toHaveText("補正");
  await expect(page.locator(".TargetPhotoThumb")).toBeVisible({ timeout: ROUTE_TIMEOUT });
  await expect(recordedArrows(page)).toHaveCount(6);
});

test("the score view links to the photos even when it opened before the first photo was accepted", async ({ page }) => {
  await startPhotoGame(page);
  await takePhoto(page);
  await expect(page.locator(".TargetCircleInput .TargetFace")).toBeVisible({ timeout: PROCESS_TIMEOUT });
  await shootSpread(page, ["10", "9", "8", "7", "6", "5"]);

  // 遅い端末・電波で、写真の受け付けがスコアの画面の読み込みより後になるのを再現する
  let accept = () => {};
  const opened = new Promise<void>((resolve) => (accept = resolve));
  await page.route(PHOTO_START, async (route) => {
    await opened;
    await route.continue();
  });
  await finishSheet(page);
  await expect(page.locator(".GameSummary")).toBeVisible();
  await expect(page.locator(".GamePhotosLink")).toHaveCount(0);

  accept();
  await expect(page.locator(".GamePhotosLink")).toBeVisible();
});

test("shooting moves on to the next end with the camera and highlights finish after the last end's photo", async ({
  page,
}) => {
  await startPhotoGame(page);

  await takePhoto(page);
  await expect(page.locator(".PhotoCaptureBar")).toBeVisible({ timeout: PROCESS_TIMEOUT });
  // まだ撮るエンドが残っているうちは、終了を目立たせない
  await expect(page.locator(".ScoreEntryActions .finish")).not.toHaveClass(/success/);

  // 撮り終えたエンドでは「次のエンドを撮る」で、次のエンドへ進んでそのままカメラを開く
  const chooser = page.waitForEvent("filechooser");
  await page.getByRole("button", { name: "次のエンドを撮る" }).click();
  await (await chooser).setFiles({
    name: "end.jpg",
    mimeType: "image/jpeg",
    buffer: await targetJpeg(page),
  });
  await expect(page.locator(".RoundTotalsBar .EndTotalCell.current .number")).toHaveText("2");
  await expect(page.locator(".PhotoCaptureBar")).toBeVisible({ timeout: PROCESS_TIMEOUT });
  // 最後のエンドは先が無いので、撮り直すだけにして、終了を目立たせる
  await expect(page.getByRole("button", { name: "次のエンドを撮る" })).toHaveCount(0);
  await expect(page.getByRole("button", { name: "撮り直す" })).toBeVisible();
  await expect(page.locator(".ScoreEntryActions .finish")).toHaveClass(/success/);
});

test("while the photo is processed, the target screen stays usable and its photo window shows the processing", async ({
  page,
}) => {
  // 端末の処理(Worker)の返事を遅らせて、待っているあいだを見る
  await page.addInitScript(() => {
    const Original = window.Worker;
    window.Worker = class extends Original {
      set onmessage(handler: ((event: MessageEvent) => void) | null) {
        super.onmessage = handler && ((event: MessageEvent) => window.setTimeout(() => handler(event), 8000));
      }
      get onmessage() {
        return super.onmessage;
      }
    };
  });
  await startPhotoGame(page);

  await takeFourArrowsPhoto(page);
  // 画面を覆わず、的を出したまま、的の左上の写真の窓に処理中を出す
  const waiting = page.locator(".TargetFace .PhotoWaiting");
  await expect(waiting).toBeVisible();
  await expect(waiting.locator(".spinner")).toBeVisible();
  await expect(waiting).toContainText("処理中");
  await expect(page.locator(".PhotoCaptureInput")).toHaveCount(0);
  await expect(recordedArrows(page)).toHaveCount(0);

  // 処理している間も、コメントを書ける
  await page.getByRole("button", { name: "エンド 1のコメントを入力" }).first().click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel("コメント").fill("風が強い");
  await dialog.getByRole("button", { name: "保存" }).click();
  await expect(dialog).toBeHidden();
  await expect(page.locator(".CommentBar")).toContainText("風が強い");

  // 推測し終えるまでは、的を押しても矢は入らない(推測した矢は矢の無いエンドにだけ入るため)
  const face = await page.locator(".TargetCircleInput .TargetFace").boundingBox();
  if (!face) throw new Error("target not laid out");
  await page.mouse.click(face.x + face.width / 2, face.y + face.height - 60);
  await expect(recordedArrows(page)).toHaveCount(0);

  // 推測し終えたら、処理中を消して矢を入れる
  await expect(recordedArrows(page)).toHaveCount(4, { timeout: PROCESS_TIMEOUT });
  await expect(page.locator(".PhotoWaiting")).toHaveCount(0);
  await expect(page.locator(".TargetPhotoThumb")).toBeVisible();
});

test("a photo left in the middle of processing is processed when the screen is opened again", async ({ page }) => {
  // 1 度目に開いた画面では、端末の処理(Worker)が返事をしない(処理の途中で画面を閉じた)
  await page.addInitScript(() => {
    if (sessionStorage.getItem("photo-worker-stalled")) return;
    sessionStorage.setItem("photo-worker-stalled", "1");
    const Original = window.Worker;
    window.Worker = class extends Original {
      set onmessage(_handler: ((event: MessageEvent) => void) | null) {
        super.onmessage = null;
      }
      get onmessage() {
        return super.onmessage;
      }
    };
  });
  await startPhotoGame(page);
  await takeFourArrowsPhoto(page);
  await expect(page.locator(".PhotoWaiting")).toBeVisible();

  // 開き直すと、端末に置いた写真を処理し直して、推測した矢を入れる
  await page.reload();
  await expect(recordedArrows(page)).toHaveText(["X", "8", "8", "6"], { timeout: PROCESS_TIMEOUT });
});

test("after finishing, the photos are sent one by one, a photo that could not be sent does not hold back the next, and it is sent later", async ({
  page,
}) => {
  await startPhotoGame(page);
  // 結果の書き込みだけを落とす(API の一時的な不具合など)
  await page.route("**/api/v1/photos/*/analysis", (route) =>
    route.fulfill({ status: 502, body: "Bad Gateway" }),
  );

  await takePhoto(page);
  await expect(page.locator(".PhotoCaptureBar")).toBeVisible({ timeout: PROCESS_TIMEOUT });
  await page.getByRole("button", { name: "1エンド進む", exact: true }).click();
  await takePhoto(page);
  await expect(page.locator(".PhotoCaptureBar")).toBeVisible({ timeout: PROCESS_TIMEOUT });

  // 1 枚目を送れなくても、2 枚目も置き場まで送る(元の写真と表示の画像で 2 枚ずつ)
  let fileUploads = 0;
  page.on("response", (r) => {
    if (r.request().method() === "PUT" && FILE_UPLOAD.test(r.url()) && r.status() === 204) fileUploads += 1;
  });
  const saved = await finishSheet(page);
  await expect.poll(() => fileUploads, { timeout: PROCESS_TIMEOUT }).toBe(4);
  // 送れなかった写真は端末に残し、残りの枚数を知らせる
  await expect(page.locator(".PhotoUploadStatus.failed")).toContainText("残り 2 枚");

  // 電波が戻ったら、受け付けからやり直して送る
  await page.unroute("**/api/v1/photos/*/analysis");
  await page.evaluate(() => window.dispatchEvent(new Event("online")));
  await expect(page.locator(".PhotoUploadStatus")).toHaveCount(0, { timeout: PROCESS_TIMEOUT });
  await page.goto(`/score-view/photos?gameId=${saved.id}`);
  await expect(page.locator(".GamePhoto")).toHaveCount(2);
  await expect(page.locator(".GamePhoto img")).toHaveCount(2);
});

test("the photos are kept on the device while shooting, even without a connection, and sent after finishing", async ({
  page,
}) => {
  await startPhotoGame(page);
  // 電波が無い(受け付けが届かない)
  await page.route("**/api/v1/ends/*/photo", (route) => route.abort("internetdisconnected"));

  await takeFourArrowsPhoto(page);

  // 送らずに、端末で推測した矢を入れて点数を出す
  await expect(page.locator(".PhotoCaptureBar")).toBeVisible({ timeout: PROCESS_TIMEOUT });
  await expect(recordedArrows(page)).toHaveText(["X", "8", "8", "6"]);
  await expect(page.locator(".PhotoStatus")).toContainText("推測した矢 4/6 本");

  // 終了しても送れなければ、送れなかったことと残りの枚数を出す
  await finishSheet(page);
  await expect(page.locator(".PhotoUploadStatus.failed")).toContainText("残り 1 枚", { timeout: PROCESS_TIMEOUT });

  // 電波が戻ったら送り、結果を書いて知らせを消す
  await page.unroute("**/api/v1/ends/*/photo");
  const uploaded = analysisSaved(page);
  await page.evaluate(() => window.dispatchEvent(new Event("online")));
  expect((await uploaded).status()).toBe(200);
  await expect(page.locator(".PhotoUploadStatus")).toHaveCount(0);
});

test("the estimated arrows are scored right after the photo, ordered by score and easy to fix", async ({ page }) => {
  await startPhotoGame(page);
  await takeFourArrowsPhoto(page);
  // 1 エンドの矢は 6 本なので、推測が足りないことを本数で見せる
  await expect(page.locator(".PhotoCaptureBar")).toBeVisible({ timeout: PROCESS_TIMEOUT });
  await expect(page.locator(".PhotoStatus")).toContainText("推測した矢 4/6 本");
  await expect(page.locator(".PhotoPhaseBadge")).toHaveText("撮影");

  // 推測した矢は、撮ったその場で高い点数から並び、エンドの合計が出る
  await expect(recordedArrows(page)).toHaveText(["X", "8", "8", "6"]);
  await expect(page.locator(".RoundTotalsBar .EndTotalCell.current")).toContainText("32");

  // 推測が拾った矢でないものは、枠を押して外せる。外した矢は「1矢進む」で戻せる
  await page.getByRole("button", { name: "4本目の矢を外す" }).click();
  await expect(recordedArrows(page)).toHaveText(["X", "8", "8"]);
  await page.getByRole("button", { name: "1矢進む" }).click();
  await expect(recordedArrows(page)).toHaveText(["X", "8", "8", "6"]);

  // 操作は的を押すモードと同じ。エンドが満ちるまでは、推測した矢の上を押しても掴まず、新しい矢を足す
  const marks = page.locator(".TargetFace .arrow-mark");
  const first = await marks.first().boundingBox();
  if (!first) throw new Error("arrow mark not laid out");
  const x = first.x + first.width / 2;
  const y = first.y + first.height / 2;
  await page.mouse.click(x, y);
  await expect(recordedArrows(page)).toHaveText(["X", "X", "8", "8", "6"]);
  // 同じ点数どうしは入れた順のままなので、足した矢は 2 本目
  await page.getByRole("button", { name: "2本目の矢を外す" }).click();
  await expect(recordedArrows(page)).toHaveText(["X", "8", "8", "6"]);
  // 足りない矢を外へ足して満たす(推測した矢から離れた所)
  const face = await ringButton(page, "1").boundingBox();
  if (!face) throw new Error("target not laid out");
  for (const dy of [-0.45, 0.45]) {
    await page.mouse.click(face.x + face.width / 2, face.y + face.height / 2 + face.height * dy);
  }
  await expect(recordedArrows(page)).toHaveCount(6);

  // 満ちたら、矢を掴んで動かせる。動かすと並び直す(いちばん高い X の矢が最初の印)
  await page.mouse.move(x, y);
  await page.mouse.down();
  await page.mouse.move(x + 150, y + 150, { steps: 6 });
  await page.mouse.up();
  await expect(recordedArrows(page)).toHaveCount(6);
  await expect(recordedArrows(page).filter({ hasText: "X" })).toHaveCount(0);
  const values = (await recordedArrows(page).allTextContents()).map((text) =>
    text === "X" ? 11 : text === "M" ? 0 : Number(text),
  );
  expect(values).toEqual([...values].sort((a, b) => b - a));

  // 的の上の矢をタップすると(動かさずに離す)、その矢を外す。外した矢は「1矢進む」で戻せる
  const before = await recordedArrows(page).allTextContents();
  const tapped = await marks.first().boundingBox();
  if (!tapped) throw new Error("arrow mark not laid out");
  await page.mouse.click(tapped.x + tapped.width / 2, tapped.y + tapped.height / 2);
  await expect(recordedArrows(page)).toHaveCount(5);
  await expect(marks).toHaveCount(5);
  await page.getByRole("button", { name: "1矢進む" }).click();
  await expect(recordedArrows(page)).toHaveText(before);
});

test("retaking the photo replaces the arrows with the new estimates", async ({ page }) => {
  await startPhotoGame(page);
  await takeFourArrowsPhoto(page);
  await expect(recordedArrows(page)).toHaveCount(4, { timeout: PROCESS_TIMEOUT });

  // 撮り直すと、前の写真の推測で入れた矢を外し、新しい写真の推測を入れ直す(描いた的には矢が無い)
  const chooser = page.waitForEvent("filechooser");
  await page.getByRole("button", { name: "撮り直す" }).click();
  await (await chooser).setFiles({
    name: "end.jpg",
    mimeType: "image/jpeg",
    buffer: await targetJpeg(page),
  });
  await expect(page.locator(".PhotoCaptureBar .PhotoStatus")).toContainText("矢を見つけられませんでした", {
    timeout: PROCESS_TIMEOUT,
  });
  await expect(recordedArrows(page)).toHaveCount(0);
  await expect(page.locator(".RoundTotalsBar .EndTotalCell.current .number")).toHaveText("1");
});

test("a photo game reopened from the score view goes back to shooting", async ({ page }) => {
  await startPhotoGame(page);
  // 推測した矢が入っていても、写真を撮ったエンドだけなら撮影に戻す
  await takeFourArrowsPhoto(page);
  await expect(recordedArrows(page)).toHaveCount(4, { timeout: PROCESS_TIMEOUT });
  const uploaded = analysisSaved(page);
  await finishSheet(page);
  expect((await uploaded).status()).toBe(200);

  await page.getByRole("button", { name: "編集(入力画面に戻る)" }).click();
  await expect(page).toHaveURL(/\/game\/score-card$/, { timeout: ROUTE_TIMEOUT });

  // 写真を撮ったエンドの次を、撮影で開く
  await expect(page.locator(".PhotoPhaseBadge")).toHaveText("撮影");
  await expect(page.locator(".RoundTotalsBar .EndTotalCell.current .number")).toHaveText("2");
  await expect(page.locator(".PhotoEmpty")).toBeVisible();

  // 撮ったエンドへ戻ると、送り終えた写真(置き場の表示の画像)を的に重ねる
  await page.getByRole("button", { name: "1エンド戻る" }).click();
  await expect(page.locator(".TargetPhoto")).toBeVisible({ timeout: ROUTE_TIMEOUT });
  await expect(recordedArrows(page)).toHaveText(["X", "8", "8", "6"]);
});

test("going back and forth between ends shows each end's light image kept on the device", async ({ page }) => {
  await startPhotoGame(page);
  await takeFourArrowsPhoto(page);
  await expect(recordedArrows(page)).toHaveCount(4, { timeout: PROCESS_TIMEOUT });
  const firstImage = await page.locator(".TargetPhoto").getAttribute("src");

  await page.getByRole("button", { name: "次のエンドを撮る" }).click();
  await takePhoto(page);
  await expect(page.locator(".PhotoCaptureBar")).toBeVisible({ timeout: PROCESS_TIMEOUT });
  await expect(recordedArrows(page)).toHaveCount(0);

  // 前のエンドに戻ると、そのエンドの荒い画像と矢に戻る(同じ画像を読み直さない)
  await page.getByRole("button", { name: "1エンド戻る" }).click();
  await expect(recordedArrows(page)).toHaveText(["X", "8", "8", "6"]);
  await expect(page.locator(".TargetPhoto")).toHaveAttribute("src", firstImage ?? "");
});

test("the input mode chosen at setup is kept for the next game", async ({ page }) => {
  await startPhotoGame(page);

  await page.goto("/game/setup");

  await expect(
    page.getByRole("group", { name: "入れ方" }).getByRole("button", { name: "写真" }),
  ).toHaveAttribute("aria-pressed", "true");
});

test("the unsent photo of a deleted game waits quietly and is sent after the game is restored", async ({
  page,
}) => {
  await startPhotoGame(page);
  await page.route("**/api/v1/ends/*/photo", (route) => route.abort("internetdisconnected"));
  await takeFourArrowsPhoto(page);
  await expect(page.locator(".PhotoCaptureBar")).toBeVisible({ timeout: PROCESS_TIMEOUT });
  const saved = await finishSheet(page);
  await expect(page.locator(".PhotoUploadStatus.failed")).toBeVisible({ timeout: PROCESS_TIMEOUT });
  expect((await page.request.delete(`/api/v1/games/${saved.id}`)).ok()).toBeTruthy();
  await page.unroute("**/api/v1/ends/*/photo");

  // 開き直すと送ろうとするが、ゲームがゴミ箱の中なので待つ。ホームへは飛ばされない
  const refused = page.waitForResponse((r) => /\/ends\/\d+\/photo$/.test(r.url()));
  await page.goto("/diary");
  expect((await refused).status()).toBe(404);
  await expect(page.getByLabel("本文")).toBeVisible();
  await expect(page.locator(".PhotoUploadStatus")).toHaveCount(0);
  await expect(page).toHaveURL(/\/diary$/);

  await page.goto("/score-log/trash");
  const uploaded = analysisSaved(page);
  await page
    .locator(".TrashList .ScoreLogGame", { hasText: String(saved.id) })
    .locator(".RestoreGameButton")
    .click();
  expect((await uploaded).status()).toBe(200);
});

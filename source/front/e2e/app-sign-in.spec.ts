import { createSign, generateKeyPairSync, type KeyObject } from "node:crypto";
import { expect, test } from "@playwright/test";
import { createIdTokenVerifier, verifyIdToken } from "../src/lib/auth/idToken";
import { ensureRegistered } from "./ensureRegistered";

// アプリのログイン(Authorization: Bearer <ID トークン>)。トークンの確かめは自前の鍵で署名したもので、
// route handler の通し方は、モックのログインで起こした画面と API で確かめる

const USER_POOL_ID = "ap-northeast-1_Example01";
const WEB_CLIENT = "web-client";
const ANDROID_CLIENT = "android-client";
const KEY_ID = "test-key";

const keys = generateKeyPairSync("rsa", { modulusLength: 2048 });
const otherKeys = generateKeyPairSync("rsa", { modulusLength: 2048 });

const base64url = (value: object) => Buffer.from(JSON.stringify(value)).toString("base64url");

function idToken(claims: object = {}, key: KeyObject = keys.privateKey): string {
  const now = Math.floor(Date.now() / 1000);
  const body = [
    base64url({ alg: "RS256", kid: KEY_ID }),
    base64url({
      sub: "user-sub",
      "cognito:username": "user-name",
      email: "archer@example.com",
      iss: `https://cognito-idp.ap-northeast-1.amazonaws.com/${USER_POOL_ID}`,
      aud: ANDROID_CLIENT,
      token_use: "id",
      iat: now,
      exp: now + 3600,
      ...claims,
    }),
  ].join(".");
  return `${body}.${createSign("RSA-SHA256").update(body).sign(key, "base64url")}`;
}

function verifier() {
  const created = createIdTokenVerifier(USER_POOL_ID, [WEB_CLIENT, ANDROID_CLIENT]);
  // 公開鍵を取りに行かせない
  created.cacheJwks({
    keys: [{ ...keys.publicKey.export({ format: "jwk" }), kid: KEY_ID, alg: "RS256", use: "sig", kty: "RSA" }],
  });
  return created;
}

test("画面とアプリのどちらのクライアントの ID トークンも通す", async () => {
  for (const aud of [WEB_CLIENT, ANDROID_CLIENT]) {
    const token = idToken({ aud });
    expect(await verifyIdToken(verifier(), token)).toEqual({
      token,
      sub: "user-sub",
      username: "user-name",
      email: "archer@example.com",
    });
  }
});

const PAST = Math.floor(Date.now() / 1000) - 7200;
const REJECTED: [string, () => string][] = [
  ["期限が切れた", () => idToken({ iat: PAST, exp: PAST + 3600 })],
  ["別のクライアントの", () => idToken({ aud: "other-client" })],
  ["別のプールの", () => idToken({ iss: "https://cognito-idp.ap-northeast-1.amazonaws.com/ap-northeast-1_Other" })],
  ["アクセストークンの", () => idToken({ token_use: "access" })],
  ["別の鍵で署名した", () => idToken({}, otherKeys.privateKey)],
  [
    "中身を書き換えた",
    () => {
      const [header, , signature] = idToken().split(".");
      const [, payload] = idToken({ sub: "someone-else" }).split(".");
      return [header, payload, signature].join(".");
    },
  ],
  ["JWT でない", () => "not-a-token"],
];
for (const [name, token] of REJECTED) {
  test(`${name}トークンは通さない`, async () => {
    expect(await verifyIdToken(verifier(), token())).toBeNull();
  });
}

test("アプリのログインは、クッキーの利用者でなくトークンの利用者として通す", async ({ page, request }) => {
  await ensureRegistered(page);
  const sub = `app-user-${Date.now()}`;
  const headers = { authorization: `Bearer mock-token-${sub}` };

  // まだ行の無い利用者。クッキーの利用者(登録済み)に格上げされていれば 200 になる
  expect((await page.request.get("/api/v1/users/me", { headers })).status()).toBe(404);

  // ブラウザが勝手に付けるログインではないので、CSRF の守りには掛からない
  const ensured = await request.post("/api/v1/users/me/ensure", {
    data: { name: "アプリの利用者" },
    headers: { ...headers, "sec-fetch-site": "cross-site" },
  });
  expect(ensured.status()).toBe(200);
  const me = await request.get("/api/v1/users/me", { headers });
  expect((await me.json()).sub).toBe(sub);
});

test("確かめられないトークンは、クッキーでログインしていても、公開の API でも断る", async ({ page }) => {
  await ensureRegistered(page);
  const headers = { authorization: "Bearer broken" };
  for (const path of ["users/me", "public/ranking"]) {
    expect((await page.request.get(`/api/v1/${path}`, { headers })).status()).toBe(401);
  }
  // 死活の確かめは、トークンに関わらず通す
  expect((await page.request.get("/api/v1/health", { headers })).status()).toBe(200);
});

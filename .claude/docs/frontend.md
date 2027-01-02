# フロントエンド(`source/front`)

Next.js(App Router)・React 19。スマホで使う前提の画面が多い。

## 形

| 置き場所 | 中身 |
| --- | --- |
| `src/app/` | ページ。どれも `"use client"` で、データはブラウザから API を叩いて読む。`src/app/api/v1` は API へ流す route handler |
| `src/components/` | コンポーネント(階層は無く、一つのディレクトリに並べる)。ログインの門は `AuthGate.tsx` |
| `src/lib/api/` | API の呼び出し(`client.ts`)と型(`schemas.ts`・生成した `openapi.d.ts`) |
| `src/lib/auth/` | ログインの形(`mock` / `cognito`)とモックの利用者、今の利用者(`currentUser.ts`) |
| `src/lib/score/` | 点数の決まり(`scoreConfig.ts`)と点数の入力の状態(`scoreManager.ts`・`useScoreGame.ts`) |
| `src/lib/text/` | 画面の文言(`ja/`・`en/`)。コンポーネントに文言を直に書かない |
| `src/lib/` のほか | 画面をまたいで残す値(`storage.ts`)、メニューとホームの行き先(`destinations.ts`)など、画面に依らない処理 |
| `src/hooks/` | 共有の hook(`useLoad`・`useOnResume` など) |
| `amplify/` | Amplify Gen 2 の Cognito の定義(認証だけ。データは API が持つ) |
| `e2e/` | Playwright の spec(`.claude/docs/testing.md` の「E2E」) |

## API

- 呼び出しは `src/lib/api/client.ts` の関数にまとめる(エンドポイント一つに関数一つ)。ページから `fetch` を直に書かない
- 失敗は `ApiError` になる。画面には `toErrorDetails()` を `ApiErrorAlert` に渡して出す
- `client.ts` の `handleApiError` が、API のエラーをエラーの集積(`POST /error-reports`)に送り、ホームへ戻す(`ApiErrorRedirect`)。入力の不備(422)・重なり(409)は画面に残す。ログインの切れ(401)と登録の前の 404 は AuthGate に任せ、どちらもしない。画面が受けて扱うステータス(他人のプロフィールの 403 など)は、`request` に `expectedStatuses` を渡して外す
- 書いた文・記録を送る関数と、裏で流すもの(写真の送り)には `KEEP_INPUT` など `stayOnPageStatuses: 'all'` を渡し、どのエラーでも画面に残す(ホームへ戻すと、書いたものが画面ごと消える)。呼ぶ画面は、失敗を知らせて送り直せるようにする
- 無いページ(`src/app/not-found.tsx`)も集積に送ってホームへ戻す
- 画面が見えている間は、`ApiWarmUp.tsx` が 1 分ごとに `GET /warm-up` を叩き、API(Lambda)の実行環境と db の接続を温めておく。点数の入力は保存まで API を叩かないので、温めないと保存が冷えた API に当たって数秒かかる
- 型は手で書かない。`src/lib/api/openapi.d.ts` は API の OpenAPI から `npm run types` で作り、`schemas.ts` は名前を付け直すだけにする(`export type GameRead = Schemas['GameRead']`)。API を変えたら作り直す(`.claude/docs/backend.md` の「OpenAPI とフロントの型」)
- 応答に無い欄が要る画面の状態は、生成した型を広げた型を画面の側で作る。`schemas.ts` に手書きの型を戻さない
- 向け先は `NEXT_PUBLIC_API_BASE_URL`(既定 `http://localhost:8000/api/v1`)

## ログイン

- `NEXT_PUBLIC_AUTH_MODE=mock` なら Amplify を通さず `NEXT_PUBLIC_MOCK_USER_*` の利用者としてログインした扱いにし、`Bearer mock-token-<sub>` を送る。API の `AUTH_MODE=mock` と揃える
- `cognito` なら Amplify の `Authenticator` でログインし、ID トークンを送る
- 二段階認証(認証アプリの TOTP)は任意で、本人が設定の画面(`TwoFactorAuth.tsx`)で決める。サインインでコードを求めるのは `Authenticator` がする。モックのログインでは出さない。認証アプリを無くした人は、本人であることを確かめたうえで、管理者が `aws cognito-idp admin-set-user-mfa-preference --user-pool-id <プール> --username <sub> --software-token-mfa-settings Enabled=false` で外す
- パスワードは 12 文字以上(`amplify/backend.ts`)。`main` のプールだけ削除保護を付ける
- 本人が発行したトークン(設定の画面の `AccessTokens.tsx`)で `Authorization: Bearer arc_...` と来た要求は、route handler がクッキーを見ずに `x-archieves-access-token` へ載せ替えて流す(Claude Code などの AI が `<サイト>/api/v1/*` を読むため)。MCP の `mcp/<トークン>` も、トークンをヘッダーに載せ替えて `mcp` へ流す。どこまで通すかは API が決める(`.claude/docs/backend.md` の「認証」)
- Android アプリは `Authorization: Bearer <Cognito の ID トークン>` で来る。route handler はクッキーを見ずに、画面と同じ検証(`src/lib/auth/idToken.ts`)に通す。アプリのクライアントは画面と別(`amplify/backend.ts` の `AndroidClient`。ID は `amplify_outputs.json` の `custom`)。確かめられないトークンは、公開の API でも 401 にする。モックのログインでは `mock-token-<sub>` を受ける
- 本人の記録の API は利用者の id を送らない(API がログインから本人を引く)。他人を見る画面(プロフィール・ランキング・スコアの公開ページ)は `/public/*` を読む
- route handler の守り: クッキーのログインでの書き込みは、`Sec-Fetch-Site` がよそのサイトなら 403(CSRF)。`.`・`..` のパスは流さない。応答に `cache-control` が無ければ `no-store` を付ける(本人のデータを CDN に溜めさせない)
- スコアの公開ページ(`/score-share`。`src/lib/scoreShare.ts` の `isPublicPath`)はログインしていなくても開ける。`AuthGate` の `Authenticator` と登録の確かめ、メニュー(`Nav`)、エラーでホームへ戻すこと(`ApiErrorRedirect`)を外す。route handler は `public/*` の API を、ログインしていなければ利用者なしで流す
- ホーム・使い方・ランキング・プロフィール(`src/lib/auth/openPaths.ts` の `isOpenPath`)は、ログインしていなくても開ける。ログインしていればいつもの画面、していなければ `useSignedIn()` が false になり、公開の分だけを出す(ホームは紹介とサインインのボタン、メニューはランキング・使い方・サインイン、ランキングは全体公開の人だけで組織では絞らない、プロフィールは `/public/*` が見せる分だけ)。サインインのボタンは `/signin`(門を通ったらホームへ戻す)へ行く
- モックのログインでは、クッキー `archieves-mock-signed-out` があると、画面も route handler もログインしていない扱いにする(E2E の `e2e/signed-out.spec.ts`)
- `AuthGate.tsx` は `amplify_outputs.json` を import するので、`predev`・`pretypecheck`・`pretest:e2e` が `amplify_outputs.example.json` から写す(`scripts/ensure-amplify-outputs.mjs`)。本物は `npx ampx sandbox` が書く(git には入れない)

## 状態

- GET の読み込みは `src/hooks/useLoad.ts`(`{ data, loading, error }`。deps が変わると読み直し、古い応答は捨てる)。ページに `useState` + `useEffect` + `cancelled` を書き写さない。SWR などは使っていない
- 件数の増えていく一覧は `src/hooks/usePagedList.ts` と `LoadMoreButton.tsx` で少しずつ読む。API の既定(100 件)で黙って切れる読み方をしない。読み込んだ数を全部の数として出さない
- 非冪等な POST を StrictMode で二度送らないよう、`useRunOnce`(`src/lib/useRunOnce.ts`)を使う
- 点数の入力は `ScoreManager`(可変のクラス)が持ち、`useScoreGame` が React の状態に写す。記録は手元のキャッシュ(形は `src/lib/score/scoreSheetCache.ts`、読み書きは `src/lib/storage.ts`。ログインの sub ごとに分ける)にだけ書き、保存・終了のときに `PUT /games/sheet` で丸ごと送る。考え方は `source/front/docs/state-management-best-practices.md`
  - 保存したゲームの入力は、読んだときの `revision` を持つ。開き直したとき、保存していない変更が無ければ API の記録に合わせる。変更があり、ほかの画面・端末でも変わって・消えていたら、保存が `SheetConflictError` になり、`SheetConflictModal.tsx` でどうするかを尋ねる
- 画面をまたいで残す値は `localStorage`。読み書きは `src/lib/storage.ts` にまとめ、ページ・コンポーネントから直に触らない(言語は `src/lib/text/locale.ts`、メニューの位置は `src/lib/menuPosition.ts` が持つ)

## 見た目

- 見た目は `src/app/globals.css` の class で書く(UI のライブラリ・Tailwind は使わない)。ログインの画面だけ `@aws-amplify/ui-react` の `Authenticator`
- グラフはライブラリを使わず SVG で書く(`ScoreTrendChart.tsx`)

## コマンド

`source/front` で:

| コマンド | 中身 |
| --- | --- |
| `npm run dev` | `next dev --turbopack`(:3100)。API と一緒に起こすなら `source/back` の `python -m tools.dev` |
| `npm run dev:remote` | 手元の画面(:3200、ビルド先 `.next-remote`)を AWS の develop 環境の API・Cognito に繋いで起こす(`scripts/dev-remote.mjs`。VS Code の F5 の「dev」)。関数 URL・合言葉・`amplify_outputs.json` を、`admin`(`ARCHIEVES_DEV_AWS_PROFILE` で変えられる)のプロファイルで起こすたびに引き、合言葉はファイルに残さない。`amplify_outputs.json` は develop のものに上書きされる |
| `npm run typecheck` | `tsc --noEmit` |
| `npm run lint` | `eslint .` |
| `npm run types` | `../back/openapi.json` から `src/lib/api/openapi.d.ts` を作る |
| `npm run test:e2e` | Playwright。先にテスト用の API サーバーを起こす |

- `next dev` のビルド先は `ARCHIEVES_WEB_DIST_DIR`(既定 `.next`)。`next dev` はビルド先ごとに一つしか動かないので、テスト・確かめで二つ目を起こすときは `.next-test` にする

# 作り方

## 選んだ形

iOS を保留にしたので、Android だけを標準の道具(Kotlin・Jetpack Compose・Room・WorkManager・CameraX)で作る。Kotlin Multiplatform は、今は入れない。使わない仕組みのために、ビルドとライブラリの選び方が縛られるのを避ける。

点数の決まりと写真の処理だけは、Android の部品に触らない Kotlin のモジュール(`core`)に分ける。iOS を再開するときは、このモジュールを Kotlin Multiplatform に変えて共有する。

- `core` では `android.*`・`java.*` を使わない。写真は画素の配列で受け取り、復号は `app` がする
- ライブラリは、同じ機能なら Kotlin Multiplatform にも対応したもの(Ktor・kotlinx.serialization・Room)を選ぶ
- 画面は Jetpack Compose で書く。Compose Multiplatform と同じ API なので、多くはあとで移せる

## iOS も作るときに比べた案

| 案 | Android | iOS | Web | 良い所 | 困る所 |
| --- | --- | --- | --- | --- | --- |
| A. 全部別々 | Kotlin・Compose | Swift・SwiftUI | 今の Next.js | それぞれに一番合う | 点数の決まりと写真の処理を 3 回書き、3 回直す |
| B. 中身だけ共有 | Kotlin・Compose | Kotlin の中身・SwiftUI | 今の Next.js | iOS らしい画面になる | 画面を 3 回作る |
| C. 中身と画面を共有(再開するときの提案) | Kotlin・Compose | Kotlin の中身・Compose、一部 SwiftUI | 今の Next.js | 画面を作るのは 2 回で済む | iOS の文字入力などに確かめが要る |
| D. 全部 Kotlin | Kotlin・Compose | C と同じ | Compose の Web | 一つで済む | Web の Compose はまだ Beta。公開ページも作り直しになる |

Flutter・React Native は、Android にとって一番良い方法を選ぶという決まりに合わないので外した。

### C を勧める理由

- Android の質を落とさない。Compose Multiplatform は Jetpack Compose と同じコンパイラ・ランタイム・API で、Android 向けの部品も `androidMain` からそのまま使える
- 一番壊れやすい写真の処理(約 2,800 行)と点数の決まりを、アプリの 2 つで一度だけ書けばよい
- 後戻りできる。画面を SwiftUI に替えたくなったら、その画面だけ替えればよく、中身は残る(C から B へ移れる)

### C の危ない所

| 危ない所 | 確かめ方 | だめだったとき |
| --- | --- | --- |
| iOS での日本語入力。標準の入力は Compose の独自のもので、iOS のネイティブの入力はまだ Experimental | 日記とコメントの画面を最初の試作に入れ、実機で変換・長文を試す | その画面だけ SwiftUI にする |
| 的をなぞるときの指への追従 | 的の画面を実機で試す | 的の部分だけ UIKit で描く |
| iOS らしさ | 画面の移り・戻る操作・共有シートを実機で見る | 入り口の画面から SwiftUI に替える |

## 道具の成熟度(2027-01-02 に公式の文書で確かめた)

| 道具 | 状態 |
| --- | --- |
| Kotlin | 2.5.0 が最新。2.5.20 は 2027 年 3 月の予定 |
| Kotlin Multiplatform(Android・iOS) | Stable。Google も Android と iOS の間の共有に公式に対応 |
| Compose Multiplatform(Android・iOS) | Stable |
| Compose Multiplatform(Web) | Beta |
| Kotlin/JS | Stable |
| Kotlin/Wasm | 2.5.0 でコンパイラが Stable。TypeScript の型の書き出しは Experimental |
| Swift export(Swift から Kotlin を呼ぶ新しい方法) | 2.5.0 で Beta。今は Objective-C 経由の方法を使い、Stable になったら移る |

## 形

```
source/
  front/            今の Web(Next.js)
  back/             今の API(FastAPI)
  android/
    core/           点数の決まり・写真の処理。Android に依らない Kotlin
    app/            画面・API・保存・同期・カメラ・裏での送信・通知
  testdata/         Web とアプリの両方に通すテストデータ(JSON・描いた写真)
```

同じリポジトリに置く。API の変更と、Web・Android の画面の変更を一つのプルリクで揃えられる。

### 何を共有し、何を分けるか

| 部品 | iOS を再開したとき | Web との間 |
| --- | --- | --- |
| API の型 | 共有。`source/back/openapi.json` から生成 | 同じ `openapi.json` から TypeScript を生成(今と同じ) |
| 点数の決まり(`src/lib/score`) | 共有 | 別々に書き、同じテストデータを通す |
| 写真の処理(`src/lib/photo/vision`) | 共有 | 別々に書き、同じテストデータを通す。のちに Kotlin 側へ揃えるか判断する |
| 保存・同期 | 共有(Room) | 別々 |
| 文言(日本語・英語) | 共有 | `src/lib/text` から書き出して揃える |
| 画面 | 共有。一部だけ分ける | 別々 |
| カメラ・裏での送信・通知・ログインの保存 | 分ける | 別々 |

### 写真の処理を Web と揃える

結果がずれると、同じ写真なのに端末によって点が変わる。

- 描いた写真と、途中の結果(的の位置・線分・矢の先)を JSON で `testdata` に置き、両方のテストで許す誤差に収まることを確かめる
- 処理のバージョン(`ANALYZER_VERSION`。今は `web-3`)は、アプリでは `app-1` のように分け、どちらで処理したかを残す
- 利用者の写真はリポジトリに置かない
- 将来は、Kotlin の処理を Kotlin/JS か Kotlin/Wasm で Web からも使えば一つにできる。Web での速さが今より落ちないと測れてから決める

## 保存と同期

手元の db を正とし、画面は手元だけを読み書きする。通信は裏で行う。

1. 矢を入れるたびに手元の db に書く
2. 終了を押したら、送り待ちに積んで、すぐスコアの画面に出す
3. 裏の送り係が `PUT /games/sheet` を送る。新しいゲームは `client_key` で、やり直しても二重にならない
4. 返ってきたエンドの id を使って、写真を送る
5. 起動したとき・画面に戻ったときに、サーバーの変更を差分で読む

同じゲームを別の端末で直していたときは、黙って上書きせず、どちらを残すかを本人に選んでもらう。

## API の変更

### 最初に要るもの

| 変更 | 今 | どうする |
| --- | --- | --- |
| アプリのログイン | Web の route handler がクッキーだけを見る。API の Lambda は IAM 認証で、アプリから直には呼べない | route handler に `Authorization: Bearer <Cognito の ID トークン>` も受けさせ、今と同じ検証に通す。アプリ用の Cognito のクライアントを足す。クッキーを使わない要求なので、CSRF の確かめは要らない |
| 上書きの衝突 | `PUT /games/sheet` は後から来た方で丸ごと上書きする | ゲームに更新の番号を足し、古い番号で来たら 409 を返す。番号を送らない Web は今のまま通す |
| 差分の読み込み | 全部を読み直すしか無い | 「この時刻より後に変わった・消えた」を返す口を足す |
| 最低のバージョン | 無い | 古いアプリに更新を求められるよう、対応する最低のバージョンを返す |

アプリは古いバージョンが長く使われる。API の変更は、欄を足すだけにし、消す・意味を変えるときは新しい口を作る。

### あとで足すもの

- プッシュ通知の端末の登録。送るのは、VPC の外にある AI の worker が合う(API の Lambda は外へ出られない)
- 公開の範囲の機能への通報とブロック([stores.md](stores.md) の「審査」)

### そのまま使えるもの

- 写真の送信。S3 の署名付き URL に直に送るので、アプリでも変わらない
- `finished` を付けた保存での AI コメントの自動の作成
- アカウントの削除(`DELETE /users/me`)

## ログイン

- Amplify Android を使い(iOS を再開したら Amplify Swift)、画面からは自前の口を通して呼ぶ。トークンの更新・二段階認証・安全な保存を自前で書かない
- ログインは今と同じメールとパスワード。ほかの会社のログイン(Google など)を足すと、iOS では同等の別のログインも要る(App Store の 4.8)

## テスト

| 対象 | 方法 | 動かす所 |
| --- | --- | --- |
| `core` | Kotlin のテスト。`testdata` を通す | Linux(エミュレータは要らない) |
| Android の画面 | Compose のテスト | Linux のエミュレータ |
| API との組み合わせ | テスト用の API(`debug/test_env`)に繋ぐ | Linux |

リポジトリが公開なので、GitHub Actions の標準のランナーは無料で使える(macOS も)。

## 出典

- [Kotlin のリリース](https://kotlinlang.org/docs/releases.html)・[部品ごとの成熟度](https://kotlinlang.org/docs/components-stability.html)・[プラットフォームごとの成熟度](https://kotlinlang.org/docs/multiplatform/supported-platforms.html)
- [Google の Kotlin Multiplatform の案内](https://developer.android.com/kotlin/multiplatform)・[Compose Multiplatform と Jetpack Compose の関係](https://kotlinlang.org/docs/multiplatform/compose-multiplatform-and-jetpack-compose.html)
- [Compose の iOS の文字入力](https://kotlinlang.org/docs/multiplatform/compose-ios-text-input.html)・[Compose Multiplatform 1.13](https://kotlinlang.org/docs/multiplatform/whats-new-compose-113.html)
- [Swift export](https://kotlinlang.org/docs/native-swift-export.html)・[Kotlin/Wasm と JavaScript](https://kotlinlang.org/docs/wasm-js-interop.html)
- [GitHub Actions の料金](https://docs.github.com/en/billing/concepts/product-billing/github-actions)

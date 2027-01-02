# Android のデプロイとテスト環境

調べた日: 2027-01-02。どこで何を確かめ、どうやって端末に届けるかの計画。建てたのは、手元のビルドとプルリクのチェックまで。作る順番は [roadmap.md](roadmap.md)。

## 環境

アプリを 3 種類(Gradle の product flavor)に分ける。別のアプリとして入るので、1 台の端末に並べて置ける。

| | local | dev | prod |
| --- | --- | --- | --- |
| 使う所 | 手元のエミュレータ・実機、CI | 自分の実機 | テスターと利用者 |
| つなぐ先 | テスト用の API に直に(`run_test_api_server.py`) | develop のサイトの `/api/v1` | 本番のサイトの `/api/v1` |
| db | `archieves_test_android` | `archieves-dev` | `archieves` |
| ログイン | モック | develop の Cognito | 本番の Cognito |
| 写真の置き場 | API のディレクトリ | develop の S3 | 本番の S3 |
| applicationId | `io.github.ichir0roie.archieves.local` | `io.github.ichir0roie.archieves.dev` | `io.github.ichir0roie.archieves` |
| アイコンと名前 | 色を変え、`local` を付ける | 色を変え、`dev` を付ける | そのまま |
| 届け方 | `adb` | Google Play の内部テスト(dev のアプリ) | Google Play の内部テスト → クローズドテスト → 製品版 |

- API・db・Cognito・S3 は、今ある本番と develop 環境をそのまま使う。Android のために AWS の環境は増やさない
- local はエミュレータも実機も `adb reverse tcp:8081 tcp:8081` を通し、`http://127.0.0.1:8081` に揃える。暗号化しない通信は local だけに許す
- ポートと db は Web の E2E(`:8080`・`archieves_test_api`)と分ける。モックの利用者が同じなので、同じ db だと互いの記録が混ざる

local では確かめられないものがある。次は dev で確かめる。

- route handler を通る道(ID トークンの検証、SigV4 の署名)
- Cognito の本物のログイン、トークンの更新、二段階認証
- S3 の署名付き URL への送信。local の API は送り先を `/photos/...` の相対の道で返すので、アプリは両方を受けられるようにする

### つなぐ先の設定

- サイトの URL と Cognito の ID は git に入れない(今の Web と同じ)。手元は git の外のファイル、CI は GitHub の Environment の秘密から読む
- 手元のファイルは `.claude/scripts/android-environment.sh` が AWS から引いて書く(`source/android/environments/<環境>.properties`)。Cognito はアプリ用のクライアント(`amplify/backend.ts` の `AndroidClient`)の ID を使う
- API の合言葉(`x-archieves-api-key`)はアプリに入れない。今と同じく route handler が付ける

## テスト

速いものを毎回、遅いものを絞って回す。

| 層 | 確かめること | 動かす所 | 回すとき |
| --- | --- | --- | --- |
| `core` の単体 | 点数の決まり・写真の処理が Web と同じ結果になる(`source/testdata`) | JVM | 毎回のプルリク |
| `app` の単体 | 送り待ちの順番・やり直し・衝突、Room の移行、画面の状態 | JVM(Robolectric、偽の API) | 毎回のプルリク |
| 画面の画像 | 明暗・日本語と英語・文字の大きさごとの見た目 | JVM | 毎回のプルリク |
| API の型 | `openapi.json` から作り直した Kotlin の型に差分が無い | JVM | 毎回のプルリク |
| 組み合わせ | 記録 → 保存 → 見返し、圏外で記録 → 復帰で送信、途中で強制終了 → 再開 | エミュレータ + テスト用の API | Android か API を変えたプルリク |
| OS の幅 | 組み合わせのうち主な道を、対応する一番古い OS と一番新しい OS で | エミュレータ | 毎晩と、リリースの前 |
| 上書きの更新 | 前のリリースに送り待ちと写真を残し、新しいものへ上げても消えない | エミュレータ | リリースの前 |
| 実機 | 下の表 | 自分の端末(dev) | 段の終わりと、リリースの前 |

- 画面の画像は、実装をユーザに見せるときの画像にも使う。エミュレータを起こさずに撮れる
- 組み合わせのテストは Gradle の Managed Device で回す。毎回のプルリクは、軽いイメージ(ATD)のうち一番古い API 30 で回す。OS の幅は通常のイメージを使う

### Web と揃えるテストデータ

`source/testdata` に置く。

- 点数(`scoring.json`): 的の大きさ・インサイドアウト・インナー10 ごとの、位置と点の組
- 写真(`photos`): Web のテストと同じ、描いた写真 10 枚
- 写真の結果(段 1 で足す): 的の位置、線分、矢の先、許す誤差

JSON は TypeScript の側から書き出す。書き出し直して差分が出たら CI で落とし、片方だけが変わるのを防ぐ。

### 実機で確かめること

エミュレータでは分からないもの。結果はリリースごとに残す。

| 確かめること | やり方 |
| --- | --- |
| カメラ | 屋外の日なたと日陰で的を撮り、的と矢が見つかる |
| 裏での送信 | 圏外で撮って画面を閉じ、画面を消したまま電波を戻す。開かずに届く |
| 省電力 | バッテリーセーバーと、しばらく使わなかった後でも届く |
| 写真の処理の時間 | 同じ写真を、同じ端末のブラウザと比べる |
| 指への追従 | 的をなぞって線の際に置く |
| ログイン | 二段階認証と、ID トークンの期限(1 時間)が切れた後の保存 |

### 手元で回すとき

- JDK は 25 に揃える(`gradle/gradle-daemon-jvm.properties`)。手元は Android Studio に入っているもの、CI はランナーに入っているものを使う。Android Gradle Plugin 9.5 は JDK 17 以上・Gradle 9.6 以上を求め、API 37 まで対応する
- SDK とエミュレータ(API 36.1)は入っている。Android Studio は Rabbit 2(2026.2.2)以上が要る。環境の作り方と実機へ入れるコマンドは `.claude/docs/android.md`
- エミュレータのテストは、手元でも CI と同じ API 30 で回す。新しい OS は手元の API 36.1 のエミュレータで見る
- Gradle とエミュレータは、Web の E2E と同じく `systemd-run` でメモリの上限を付け、E2E・ビルドと並べて回さない
- web のセッション(Claude Code on the web)には JDK と SDK の用意がまだ無い。用意しても JVM のテストだけにし、エミュレータのテストは CI に任せる

## CI

GitHub Actions に 3 つ足す。

| ワークフロー | きっかけ | すること | 秘密 |
| --- | --- | --- | --- |
| `pr-checks.yml` に `android`・`android-e2e` を足す | プルリク | lint、JVM のテスト、local のビルド、エミュレータのテスト | 使わない |
| `deploy-android-dev.yml` | develop への push(Android のファイル) | dev をビルドし、dev のアプリの内部テストへ上げる | dev のもの |
| `release-android.yml` | `android-v1.2.0` の形のタグ | テスト、prod をビルドし、内部テストへ上げる | 本番のもの |

- エミュレータは標準の Linux のランナーで動く。KVM を使う設定を一段入れ、描画は `swiftshader_indirect` を指定する
- リポジトリが公開なので、プルリクのジョブには秘密を渡さない。署名したファイルを Actions の artifact に置かない
- Action は今のワークフローと同じく commit の sha で固定する

### Google Play へ上げる

- GitHub の OIDC から Google Cloud の短い権限をもらう(Workload Identity Federation)。サービスアカウントの鍵のファイルは作らない。AWS・Claude への入り方と同じ考え方
- サービスアカウントは dev と本番で分ける。dev は develop ブランチ、本番は `android-v*` のタグからだけ引き受けられる
- 本番のサービスアカウントに渡すのは、テストのトラックへ上げる権限まで。製品版へ出すのは、人が Play Console で行う
- 上げるのは Google Play Developer API を呼ぶ小さなスクリプトにする。よく使われる Gradle Play Publisher は保守だけの状態で、Android Gradle Plugin 9.5 への対応が書かれていない
- 一番初めの 1 回は API では上げられず、Play Console から手で上げる。dev と本番で 1 回ずつ

### 署名

| 鍵 | 置き場 | 失くしたとき |
| --- | --- | --- |
| アプリの署名の鍵 | Google が持つ(Play App Signing) | 起きない |
| アップロードの鍵(dev・本番) | GitHub の Environment の秘密と、手元のパスワードマネージャ | Play Console から作り直しを頼める |

### バージョン

- 表示するバージョン(`versionName`)は、本番はタグから取る(`1.2.0`)。dev は `1.2.0-dev+<sha>`
- 内部の番号(`versionCode`)は、ビルドした時刻(1970 年からの分)にする。必ず増え、手で上げ忘れない

## 本番へ出す手順

1. develop を main へマージし、API(`deploy-api`)と画面(Amplify)のデプロイが済むのを待つ。アプリが新しい API を先に呼ばないようにする
2. main に `android-v1.2.0` のタグを打つ。ワークフローは、タグが main に入っているコミットかを確かめてから進む
3. 内部テストに届いたもの(数分で届く)を自分の端末に入れ、実機の表を通す
4. Play Console でクローズドテストへ進める
5. 問題が無ければ製品版へ進める。更新は 10% → 50% → 100% と段階を踏み、段ごとに落ちた数と API のエラーを見る

最初の製品版だけは、段階的に出せない(Google Play の決まり)。クローズドテストで見つけきる。

### 問題が出たとき

アプリは前のバージョンに戻せない。入れた人の端末にはそのまま残る。

| 起きたこと | すること |
| --- | --- |
| 段階の途中で見つかった | 配るのを止め、直したものを新しい番号で出す |
| 全員に届いた後で見つかった | 直したものを出す。記録を壊すものなら、API の最低のバージョンを上げて更新を求める |
| API の側の問題 | API を前のイメージに戻す。アプリは手元に保存して待つので、記録は消えない |

更新を求める画面を出しても、手元の記録の入力と見返しは止めない。

### 落ちたことを知る

- 落ちた数と応答なし(ANR)は Play Console で見る。部品を足さずに集まる
- 落ちた中身は、次に開いたときに今ある `POST /error-reports` へ送り、管理者の画面で Web と一緒に見る
- Crashlytics などは入れない。ストアの申告とプライバシーポリシーに書くものが増える

## API を変えるとき

古いアプリが使われ続けるので、Web だけのときより守ることが増える。

- 対応する最低のバージョンのアプリが使う `openapi.json` と今のものを CI で比べ、欄が消える・必須が増えると落とす
- 端末の db の移行は、送り待ちを必ず残す。作り直して済ませる設定(`fallbackToDestructiveMigration`)は使わない

## 人がすること

Claude では進められないもの。

| すること | いつまでに |
| --- | --- |
| Google Play の開発者アカウントを作り(25 ドル)、本人確認を済ませる | dev の自動配信の前 |
| Google Cloud のプロジェクトを作る | 同上 |
| dev と本番のアプリを Play Console に作り、最初の 1 回を手で上げる | dev は段 1、本番は段 3 |
| サービスアカウントを Play Console に招き、権限を付ける | 同上 |
| テスターを集める。12 人以上。途中で抜けるので 15 人を目安にする | 段 3 の終わり |

Google Play の外で配るアプリも、2027 年から世界で開発者の確認が要るようになる。dev も Play に登録しておけば、別の手続きが増えない見込み。

## 出典

- [テストのトラック](https://support.google.com/googleplay/android-developer/answer/9845334)・[個人のアカウントのテストの決まり](https://support.google.com/googleplay/android-developer/answer/14151465)・[段階的な公開](https://support.google.com/googleplay/android-developer/answer/6346149)・[Play App Signing](https://support.google.com/googleplay/android-developer/answer/9842756)
- [Google Play Developer API](https://developers.google.com/android-publisher/getting_started)・[Gradle Play Publisher](https://github.com/Triple-T/gradle-play-publisher)・[GitHub Actions から Google Cloud への認証](https://github.com/google-github-actions/auth)
- [Android Gradle Plugin 9.5](https://developer.android.com/build/releases/agp-9-5-0-release-notes)・[Managed Device](https://developer.android.com/studio/test/gradle-managed-devices)・[GitHub Actions の KVM](https://github.blog/changelog/2024-04-02-github-actions-hardware-accelerated-android-virtualization-now-available/)
- [Amplify Android のログインの設定](https://docs.amplify.aws/android/build-a-backend/auth/set-up-auth/)・[開発者の確認](https://developer.android.com/developer-verification)

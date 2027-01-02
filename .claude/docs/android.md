# Android(`source/android`)

Kotlin・Jetpack Compose。設計は `docs/apps/architecture.md`、進める順は `docs/apps/roadmap.md`、環境と配り方は `docs/apps/delivery.md`。

## 形

| 置き場所 | 中身 |
| --- | --- |
| `core/` | 点数の決まり・写真の処理。`main` では `android.*`・`java.*` を使わない(iOS を再開するときに共有する) |
| `app/` | 画面(`ui/`)・API(`api/`)・ログイン(`auth/`)。保存・カメラ・裏での送信もここに作る。環境ごとの名前とアイコンの色は `src/local`・`src/dev` |
| `environments/` | つなぐ先。`android-environment.sh` が書く(git には入れない) |
| `gradle/libs.versions.toml` | ライブラリのバージョン。`build.gradle.kts` に直に書かない |
| `../testdata/` | Web とアプリの両方に通すテストデータ |

- 環境は `local`・`dev`・`prod` の 3 つ。作る組み合わせは localDebug・devDebug・devRelease・prodRelease だけ
- 文言は `res/values`(日本語)と `res/values-en`(英語)。画面に直に書かない。Web の文言(`source/front/src/lib/text`)と揃える
- 色は Web の `globals.css` の変数と揃える(`ui/ArchievesTheme.kt`)
- Kotlin の警告と lint の警告は、どちらもビルドを落とす

## app の中の分け方

| 置き場所(`app/src/main/kotlin/…/archieves/`) | 中身 |
| --- | --- |
| `AppContainer.kt` | アプリに一つずつのもの(ログイン・API・端末の保存・入力の途中のゲーム・入力の好み・支払い)。`ArchievesApplication` が作り、テストは偽物で作る |
| `auth/` | ログイン。`Auth` だけを使い、Amplify に直に触らない |
| `api/` | `ArchievesApi.kt` は送り方(`get`・`post`・`put`・`patch`・`delete`)だけ。口ごとの関数は、機能ごとのファイル(`GameApi.kt` など)に `ArchievesApi` の拡張関数で書く |
| `api/ApiTypes.kt` | API の型。手で書かない。`source/back` で `.venv/bin/python -m tools.dump_kotlin_types` が `openapi.json` から作る(管理者用の口を除く全部の型) |
| `data/` | 端末に置くもの(Room)。`LocalStore` を通す。小さな値は `storeKey("名前") { 既定の値 }` を作って `load`・`save` |
| `state/` | 画面をまたぐ状態。`Session`(ログイン。API の失敗をエラーの集積 `error-reports` に送るのもここ)・`Drafts`(入力の途中のゲーム。記録は端末に書き、「終了」で `PUT games/sheet` に丸ごと送る。ほかで変わっていた・消えていたときの選び直しもここ)・`Stored`(端末に置く小さな値を `StateFlow` で持つ)・`Calls`(API の失敗を `Attempt` にする。呼ぶ側が受けて扱うステータスは `expected` に渡す) |
| `billing/` | アプリ内の支払いをつなぐ場所(`Billing`)。まだつないでおらず、`NoBilling` が何も請求せずに通す。お金のかかる書き込み(サブスク・おひねり)の前に呼ぶ |
| `photo/` | 写真モードの、画面でない所(端末に置く写真・処理・送り)。下の「写真モード」 |
| `ui/` | 画面の枠と、どの画面も使う部品(下の表) |
| `ui/<機能>/` | 機能ごとの画面 |

### 画面の作り方

- 行き先は `ui/Route.kt` の `Route` に足し、`ui/App.kt` の `entryProvider` に画面を結ぶ。下のバーに並ばない行き先は `ui/home/MoreScreen.kt` の一覧に足す
- 画面は `@Composable fun XxxScreen(引数)`。`LocalApp.current`(`AppContainer`)と `LocalNav.current`(`Navigator`: `go`・`back`・`replace`)を使う
- 画面の状態は `class XxxModel(app: AppContainer) : ScreenModel(app)` に `MutableStateFlow` で持ち、画面は `viewModel { XxxModel(app) }` で受けて `collectAsStateWithLifecycle()` で読む。引数で中身が変わる画面は `viewModel(key = "…") { … }` で分ける
- 読み込みは `Loadable<T>` に `flow.load("何を読めなかったか") { app.api.xxx() }`。画面が受けて知らせるステータス(無かった 404 など)は `flow.load("…", setOf(404)) { … }` と渡す(エラーの集積に送らない)。書き込みは `viewModelScope.launch { app.calls.attempt("…") { … } }` の結果(`Attempt.Done`・`Attempt.Failed`)で分ける。API の例外を画面まで投げない。ログインの切れは `Calls` がサインインへ戻す
- PATCH など、送った欄だけが書かれる口に、型をそのまま送らない(`ArchievesApi` は null の欄も送るので、触らない欄が null で上書きされる)。変える欄だけの `buildJsonObject { … }` を送る
- 続きを読む一覧は `PagedLoader`(`ui/ScreenModel.kt`)
- 文言は、機能ごとに `res/values/strings_<機能>.xml` と `res/values-en/strings_<機能>.xml`。名前は `<機能>_…` で始める。どの画面も使う語(保存・キャンセル・削除など)は `strings.xml`

| 部品(`ui/`) | 中身 |
| --- | --- |
| `Page.kt` | 画面の枠(題・戻る・右上の操作・下の知らせ) |
| `LoadStatus.kt` | 読み込み中の印と、失敗の知らせ・やり直し |
| `Widgets.kt` | `Panel`(白い枠)・`SectionTitle`・`Muted`・`ErrorText`・`ConfirmDialog`・`LoadMoreButton` |
| `Forms.kt` | `Field`・`Choices`(一つを選ぶ)・`IntegerField`・`IntegerDialog`・`TextDialog` |
| `Format.kt` | 日付・月・ドル・小数の出し方 |
| `RingColors.kt` | 的の帯の色 |
| `DatePick.kt` | 日付を選ぶ窓(`DatePickDialog`) |
| `Share.kt` | 端末の共有の窓へ渡す(`shareText`)・スコアの公開 URL |
| `AiFunding.kt` | AI に頼むボタンのそばに出す、費用の出どころ |
| `AppIcons.kt` | `material-icons-core` に無いアイコン |
| `Legal.kt` | 利用規約・プライバシーポリシー・ライセンスのリンク(`legalLinks()`)と、外のアプリで開く `openExternal` |
| `QrCode.kt` | QR コードを描く(`QrCode`)。試合の共有と、二段階認証の設定で使う |
| `settings/SettingsParts.kt` | 設定の行(`SettingsRow`・`ChoiceRow`・`AmountRow`)・確かめる窓(`ActionDialog`)・支払ってから書く `payThenWrite` |
| `settings/AiSettings.kt` | AI のサブスクの枠と窓(`AiPlanPanel`・`AiPlanDialogs`)。本人の設定と、組織の画面(`PlanPayer`)で使う |
| `match/MatchShareSheet.kt` | 試合の QR・コードを出すシート。試合の画面と、記入画面の「試合」の印から開く |
| `score/ArrowMap.kt` | 的と矢の位置(`ArrowMap`・`drawTargetRings`)。スコア・統計・写真で使う |
| `score/RoundScoreSheet.kt` | ラウンドの点数表(`RoundScoreSheet`)・矢の点(`ScoreChip`)・コメントのアイコン(`CommentButton`) |
| `entry/GameSetupFields.kt` | ゲームの設定の欄。始める前の設定と、記入中の設定の両方で使う。`bowLabel`・`targetLabel`・`conditionsText` もここ |

### テスト

- 画面のテストは `app/src/test/…/AppHarness.kt` を継いで書く(Robolectric。エミュレータは要らない)。`server.responses["パス"]`(GET)・`server.responses["PUT パス"]` に偽の応答を入れ、`start()` で起こし、`see`・`tap`・`tapLabel` で操作する。送った中身は `server.bodyOf("PUT パス")`
- 画面の画像は `screenshot("名前")` が `app/build/screenshots` に書き出す。ダイアログ・ボトムシートを開いたまま撮るときは `screenshotWithWindows("名前")`(`screenshot` は土台の画面しか写さない)
- 裏のコルーチンの `delay`(AI の進み具合の読み直しなど)は `ShadowLooper.idleMainLooper(6, TimeUnit.SECONDS)` で進める。`compose.waitUntil` の条件が画面を見ないもの(`server.paths` など)なら、条件の中で `compose.waitForIdle()` を呼ぶ

### 写真モード

撮る・端末で処理する・終了したあとに送る、の流れと決まりは Web(`source/front/src/lib/photo`)と同じ。処理そのものは `core` の `vision`。

| 置き場所 | 中身 |
| --- | --- |
| `photo/PhotoStore.kt` | 送り終えるまでの写真。行は Room の `queued_photos`、画像は `filesDir/photos/<id>/`(元の写真・表示の画像・荒い画像)。キャッシュには置かない |
| `photo/PhotoQueue.kt` | 撮った写真を置き、一枚ずつ `Dispatchers.Default` で処理する。`Drafts` の `DraftPhotos`(推測した矢を入れる・終了したら写真にエンドの id を付ける・捨てる)もここ |
| `photo/PhotoCodec.kt` | 写真を読む(向きを直し、`MAX_DECODED_PIXELS` に収まるよう縮めて読む)・処理して表示の画像を作る |
| `photo/PhotoUploader.kt`・`Photos.kt` | 終了したゲームの写真を送る(受け付け → 元の写真 → 表示の画像 → 結果)。送り終えたら端末から消す。画面からも WorkManager からも `Photos.upload()` の一つの口で送る |
| `photo/PhotoUploadWorker.kt` | アプリを閉じたあとの送り(WorkManager。電波のある所でだけ動き、送れなければ間を空けてやり直す) |
| `photo/PhotoSource.kt`・`ui/photo/SystemPhotoSource.kt` | カメラ(端末のカメラアプリ。`FileProvider` で渡すので CAMERA の権限は要らない)と写真の選択(Photo Picker) |
| `ui/photo/` | 記入画面に足す部品(`rememberPhotoEntry`)・的を合わせる画面・元の写真の一覧・矢の色登録・送りの進み具合 |

- 端末の db(`data/LocalDatabase.kt`)の形を変えたら、バージョンを上げて `AutoMigration` か `Migration` を足す(作り直しにしない。`drafts` には送っていないゲームが入っている)。書き出した形は `app/schemas`。バージョン 1 からの移し替えは `PhotoStoreTest` が確かめる
- 置き場(S3)の署名付き URL へは `Authorization` を付けずに送る。API のパスの画像は `ArchievesApi` を通して読む(`api/PhotoApi.kt`)
- テストは `PhotoHarness`(`PhotoTest.kt`)を継ぐ。カメラは `camera.next` に入れた写真を返す偽物、処理は `analyzeAs(…)` で決めた結果に差し替えられる(差し替えなければ `source/testdata/photos` の写真を本物の処理に通す)。置き場への送りは `server.uploads`、画像の応答は `server.files`

## 手元の環境

| 要るもの | 中身 |
| --- | --- |
| Android Studio | Rabbit 2(2026.2.2)以上。それより前は、使っている Android Gradle Plugin 9.5 のプロジェクトを開けない。`~/Programs/android-studio` に置く(`android.sh` がこの中の JDK を使う) |
| JDK | Android Studio に入っているもの。別に入れない |
| SDK | `~/Android/Sdk`。足りない platform・build-tools・API 30 のイメージはビルドのときに入る(ライセンスに同意済みのもの) |

- Android Studio で開くのは `source/android`(リポジトリのルートではない)。Build Variants は `localDebug` がはじめに選ばれる
- 画面を作る・デバッガーで止める・端末のログを見るのは Android Studio、テスト・ビルド・実機へ入れるのは下のコマンドか VS Code のタスク(`android: …`)。どちらも同じ Gradle の設定で回る

## コマンド

Gradle は `.claude/scripts/android.sh` から回す。JDK・SDK を見つけ、メモリの上限を付ける。

```
./.claude/scripts/android.sh :core:test :app:testLocalDebugUnitTest :app:lintLocalDebug :app:assembleLocalDebug
```

- 網羅テスト: 上のものに `:app:lintProdRelease :app:assembleProdRelease` と、下のエミュレータのテストを足す
- 画面の画像は、単体テストが `app/build/screenshots` に書き出す。エミュレータは要らない
- Gradle とエミュレータは、Web の E2E・ビルドと並べて回さない(`.claude/docs/testing.md` の「手元のメモリ」)
- Gradle の daemon は、ビルドを重ねるとヒープの外(Metaspace と malloc)が伸びる。`gradle.properties` の `MaxMetaspaceSize` と `android.sh` の `MALLOC_ARENA_MAX` で抑えてある。外すと 8G の枠に当たり、ビルドの途中で daemon ごと落とされる(`journalctl -k | grep "Killed process"` に出る)。daemon が太ったら `./.claude/scripts/android.sh --stop`
- lint が何分も終わらないとき(ふつうは 1 分以内)は、daemon のヒープが詰まって、lint がファイルを読み直し続けている(`jcmd <daemon の pid> Thread.print` で `BidirectionalTextDetector` の下を回り続ける)。待っても終わらないので、`android.sh --stop` で daemon を止めて回し直す

## エミュレータ

CI と同じ API 30 のテスト。エミュレータは Gradle が起こして止める:

```
./.claude/scripts/android.sh :app:api30LocalDebugAndroidTest -Pandroid.testoptions.manageddevices.emulator.gpu=swiftshader_indirect
```

新しい OS(API 36.1)で見る・画面を撮るときは、ユーザの AVD を書き換えないよう `-read-only` で、画面を出さずに起こす(`run_in_background`):

```
systemd-run --user --scope -q -p MemoryMax=5G -p MemorySwapMax=0 ~/Android/Sdk/emulator/emulator -avd Medium_Phone_API_36.1 -port 5590 -read-only -no-snapshot -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect
```

`adb -s emulator-5590 shell getprop sys.boot_completed` が `1` になったら:

```
ANDROID_SERIAL=emulator-5590 ./.claude/scripts/android.sh :app:connectedLocalDebugAndroidTest
```

- `ANDROID_SERIAL` を必ず付ける。付けないと、つないである実機にも入れて回す
- 終わったら `adb -s emulator-5590 emu kill` で止める

## 実機

ビルドして、入れて、開く:

```
./.claude/scripts/android-install.sh          # local。dev も渡せる
```

- 初めの一度: 端末の「設定」→「デバイス情報」の「ビルド番号」を 7 回押して開発者向けオプションを出し、「USB デバッグ」を入れる。USB でつなぎ、端末に出る確認を許可する
- ケーブル無し: 同じ Wi-Fi につなぎ、開発者向けオプションの「ワイヤレス デバッグ」→「ペア設定コードによるデバイスのペア設定」に出る番号で `adb pair <IP:ポート>`、そのあと一つ前の画面のポートで `adb connect <IP:ポート>`。`adb` は `~/Android/Sdk/platform-tools/adb`
- 端末が複数つながっているとき(エミュレータも数える)は `ANDROID_SERIAL` で指す
- dev は develop 環境(サイト・Cognito・db)につなぐ。つなぐ先のファイルが無ければ `android-environment.sh` が AWS から引いて書く。サイトを作り直した・Cognito のクライアントが変わったら、もう一度回す
- `adb devices` が `no permissions` を出したら、ケーブルを挿し直す。手元の Ubuntu は systemd が USB の権限を付けるので、udev の設定は足さなくてよい
- APK だけ要るとき: `android.sh :app:assembleLocalDebug` で `source/android/app/build/outputs/apk/local/debug/app-local-debug.apk` にできる
- release のビルドは署名をまだ決めていないので、端末には入らない(`docs/apps/delivery.md` の「署名」)

実機(Xperia 10 VI)はユーザが普段使っている端末。入れる・消すのはこのアプリ(`io.github.ichir0roie.archieves.*`)だけにし、端末の設定を変えたら元に戻す。

### local の API

local はモックのログインで、PC の `:8081` のテスト用の API につなぐ。db は Web の E2E と分ける。起こしてからアプリを開く:

```
cd source/back && .venv/bin/python debug/test_env/run_test_api_server.py --port 8081 --db archieves_test_android
```

端末からは `adb reverse tcp:8081 tcp:8081` で届く。`android-install.sh` が毎回張る。ケーブルを抜く・エミュレータを起こし直すと切れる。

## Web と揃えるテストデータ

`source/testdata/scoring.json` は Web の点数の決まりから書き出したもの。手で直さない。決まりを変えたら `source/front` で書き直し、`core` の方も同じに直す:

```
UPDATE_TESTDATA=1 npx playwright test scoring-testdata
```

`source/testdata/photos.json` は、Web の写真の処理が `source/testdata/photos` の写真に出した結果。`core` の `PhotoReferenceTest` が同じ結果になるかを確かめる。処理を変えたら `UPDATE_TESTDATA=1 npx playwright test photos-testdata` で書き直し、`core` の `vision` も同じに直す。

普段の `npm run test:e2e` は、ファイルが今の決まりと食い違うと落ちる。`photos` の中身は `source/front/e2e/photoSamples.ts` の表。

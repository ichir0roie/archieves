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
- 画面の状態は `ui/AppViewModel.kt` が一つの `AppState` で持ち、画面は `AppState` と `AppActions` だけを受ける。ログインは `auth/Auth.kt`、API は `api/ArchievesApi.kt` を通し、画面から Amplify・Ktor に触らない
- API の型(`api/ApiTypes.kt`)は手で書かない。`source/back` で `.venv/bin/python -m tools.dump_kotlin_types` が `openapi.json` から作る。使う型は `tools/dump_kotlin_types.py` の `ROOTS` に足す
- 文言は `res/values`(日本語)と `res/values-en`(英語)。画面に直に書かない
- 色は Web の `globals.css` の変数と揃える(`ui/ArchievesTheme.kt`)
- Kotlin の警告と lint の警告は、どちらもビルドを落とす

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

普段の `npm run test:e2e` は、ファイルが今の決まりと食い違うと落ちる。`photos` の中身は `source/front/e2e/photoSamples.ts` の表。

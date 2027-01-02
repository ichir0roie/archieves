# Android(`source/android`)

Kotlin・Jetpack Compose。設計は `docs/apps/architecture.md`、進める順は `docs/apps/roadmap.md`、環境と配り方は `docs/apps/delivery.md`。

## 形

| 置き場所 | 中身 |
| --- | --- |
| `core/` | 点数の決まり・写真の処理。`main` では `android.*`・`java.*` を使わない(iOS を再開するときに共有する) |
| `app/` | 画面・API・保存・カメラ・裏での送信。環境ごとの名前とアイコンの色は `src/local`・`src/dev` |
| `gradle/libs.versions.toml` | ライブラリのバージョン。`build.gradle.kts` に直に書かない |
| `../testdata/` | Web とアプリの両方に通すテストデータ |

- 環境は `local`・`dev`・`prod` の 3 つ。作る組み合わせは localDebug・devDebug・devRelease・prodRelease だけ
- 文言は `res/values`(日本語)と `res/values-en`(英語)。画面に直に書かない
- 色は Web の `globals.css` の変数と揃える(`ui/ArchievesTheme.kt`)
- Kotlin の警告と lint の警告は、どちらもビルドを落とす

## コマンド

Gradle は `.claude/scripts/android.sh` から回す。JDK・SDK を見つけ、メモリの上限を付ける。

```
./.claude/scripts/android.sh :core:test :app:testLocalDebugUnitTest :app:lintLocalDebug :app:assembleLocalDebug
```

- 網羅テスト: 上のものに `:app:lintProdRelease :app:assembleProdRelease` と、下のエミュレータのテストを足す
- 画面の画像は、単体テストが `app/build/screenshots` に書き出す。エミュレータは要らない
- Gradle とエミュレータは、Web の E2E・ビルドと並べて回さない(`.claude/docs/testing.md` の「手元のメモリ」)

## エミュレータ

手元では、ユーザの AVD を書き換えないよう `-read-only` で、画面を出さずに起こす(`run_in_background`):

```
systemd-run --user --scope -q -p MemoryMax=5G -p MemorySwapMax=0 ~/Android/Sdk/emulator/emulator -avd Medium_Phone_API_36.1 -port 5590 -read-only -no-snapshot -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect
```

`adb -s emulator-5590 shell getprop sys.boot_completed` が `1` になったら:

```
ANDROID_SERIAL=emulator-5590 ./.claude/scripts/android.sh :app:connectedLocalDebugAndroidTest
```

- `ANDROID_SERIAL` を必ず付ける。付けないと、つないである実機にも入れて回す
- 終わったら `adb -s emulator-5590 emu kill` で止める
- CI は Gradle の Managed Device(`:app:api30LocalDebugAndroidTest`)で回す

実機(Xperia 10 VI)はユーザが普段使っている端末。入れる・消すのはこのアプリ(`io.github.ichir0roie.archieves.*`)だけにし、端末の設定を変えたら元に戻す。

## Web と揃えるテストデータ

`source/testdata/scoring.json` は Web の点数の決まりから書き出したもの。手で直さない。決まりを変えたら `source/front` で書き直し、`core` の方も同じに直す:

```
UPDATE_TESTDATA=1 npx playwright test scoring-testdata
```

普段の `npm run test:e2e` は、ファイルが今の決まりと食い違うと落ちる。`photos` の中身は `source/front/e2e/photoSamples.ts` の表。

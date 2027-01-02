# Android・iOS アプリと Web の 3 対応

調べた日: 2027-01-02。Android アプリを Kotlin で作り直し、iOS アプリも同時に進め、Web と 3 つで提供するための調査と設計。実装はまだ始めていない。

| 文書 | 中身 |
| --- | --- |
| [platform-comparison.md](platform-comparison.md) | アプリにすると何が良くなるか(バックグラウンド・処理の速さ・保存・送受信)。Web・Android・iOS の比較 |
| [architecture.md](architecture.md) | 3 対応の作り方の比較と提案。共有するもの・分けるもの、API の変更 |
| [stores.md](stores.md) | ストアの審査・課金・費用・開発環境 |
| [roadmap.md](roadmap.md) | 進める順番と、次へ進む条件 |

## 結論

- アプリにする値打ちが一番大きいのは、写真の送信と保存の確かさ。画面を閉じても送信が続き、OS の都合で記録が消えなくなる
- 写真の処理は、アプリにするだけでは大きく速くならない。速くなるのは複数のコアに分けたとき。試作で測ってから判断する
- Android は Kotlin と Jetpack Compose で作る。カメラ・バックグラウンドの送信・保存は、Android の標準の部品を直に使う
- iOS とは Kotlin Multiplatform で中身(点数の決まり・写真の処理・保存・同期)を共有する。画面も Compose Multiplatform で共有し、合わない画面だけ SwiftUI で作る
- Web は今の Next.js を残す。点数の決まりと写真の処理は、同じテストデータを Web とアプリの両方に通して、結果のずれを防ぐ
- API は今のものを使う。最初に要る変更は、アプリのログインを受ける・上書きの衝突を見つける・差分で読む・最低のバージョンを返す、の 4 つ

## 決まっていること

- Android アプリは Kotlin で作り直す。Web を包んだだけのアプリ(WebView・TWA)にはしない
- Android にとって一番良い方法を選ぶ
- iOS も同時に進める
- Web・Android・iOS の 3 つに対応する

## まだ決まっていないこと

| 決めること | 提案 | 理由 |
| --- | --- | --- |
| iOS の画面の作り方 | Compose Multiplatform で共有し、合わない画面だけ SwiftUI | 画面が 33 あり、3 回作ると直す手間も 3 倍になる。Android では Jetpack Compose そのものなので、Android の質は落ちない |
| 最初のバージョンの範囲 | 記録・写真・スコアの見返し・日記・統計 | 射場で使う機能から出す。管理者の画面は Web だけに置く |
| アプリの中の課金 | 最初は載せない | 後払いの段の料金は、ストアの課金の形に合わない([stores.md](stores.md) の「課金」) |
| Mac を用意するか | 用意する | ビルドは GitHub Actions でできるが、実機での調整とデバッグに要る |
| ストアの開発者アカウントの種類 | 法人が無ければ個人 | 個人だと、Google Play で 12 人 14 日のテストが要る |

# Android・iOS アプリと Web の対応

調べた日: 2027-01-02。Android アプリを Kotlin で作り直し、Web と並べて提供するための調査と設計。実装は土台([roadmap.md](roadmap.md) の段 0)から始め、ログインと記録の表示まで進んだ。

iOS アプリは保留(2027-01-02 に決めた)。Mac と iPhone が無く、実機で確かめられないため。調べたことは、再開するときのために残す。

| 文書 | 中身 |
| --- | --- |
| [platform-comparison.md](platform-comparison.md) | アプリにすると何が良くなるか(バックグラウンド・処理の速さ・保存・送受信)。Web・Android・iOS の比較 |
| [architecture.md](architecture.md) | 作り方の比較と、選んだ形。共有するもの・分けるもの、API の変更 |
| [stores.md](stores.md) | ストアの審査・課金・費用・開発環境 |
| [roadmap.md](roadmap.md) | 進める順番と、次へ進む条件 |
| [delivery.md](delivery.md) | テスト環境・CI・Google Play へのデプロイ |

## 結論

- アプリにする値打ちが一番大きいのは、写真の送信と保存の確かさ。画面を閉じても送信が続き、OS の都合で記録が消えなくなる
- 写真の処理は、アプリにするだけでは大きく速くならない。速くなるのは複数のコアに分けたとき。試作で測ってから判断する
- Android は Kotlin と Jetpack Compose で作る。カメラ・バックグラウンドの送信・保存は、Android の標準の部品を直に使う
- 点数の決まりと写真の処理は、Android の部品に触らない Kotlin のモジュールに分ける。Android のテストが速くなり、iOS を再開するときにそのまま使える
- iPhone の利用者には、今までどおり Web を使ってもらう
- Web は今の Next.js を残す。点数の決まりと写真の処理は、同じテストデータを Web とアプリの両方に通して、結果のずれを防ぐ
- API は今のものを使う。最初に要る変更は、アプリのログインを受ける・上書きの衝突を見つける・差分で読む・最低のバージョンを返す、の 4 つ

## 決まっていること

- Android アプリは Kotlin で作り直す。Web を包んだだけのアプリ(WebView・TWA)にはしない
- Android にとって一番良い方法を選ぶ
- 対応するのは Web と Android。iOS は保留し、Mac と iPhone が揃ったら考え直す
- applicationId は `io.github.ichir0roie.archieves`。公開した後は変えられない
- Google Play の開発者アカウントは個人。12 人以上が 14 日続けて参加するクローズドテストが要る
- 実機の確かめは Xperia 10 VI(Android 16)で行う。普段使いの端末なので、初期化や設定の変えっぱなしをしない

## まだ決まっていないこと

| 決めること | 提案 | 理由 |
| --- | --- | --- |
| 最初のバージョンの範囲 | 記録・写真・スコアの見返し・日記・統計 | 射場で使う機能から出す。管理者の画面は Web だけに置く |
| アプリの中の課金 | 最初は載せない | 後払いの段の料金は、ストアの課金の形に合わない([stores.md](stores.md) の「課金」) |
| 対応する一番古い Android | Android 8(API 26) | Amplify と Compose の下限(API 24)に近く、試す OS を増やしすぎない |
| dev のアプリの配り方 | Google Play の内部テスト | 本番と同じ仕組みで済み、Firebase を足さなくてよい([delivery.md](delivery.md)) |

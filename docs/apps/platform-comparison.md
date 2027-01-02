# Web・Android・iOS の比較

アプリにすると何が良くなるかを、今の Web の作りと比べる。iOS アプリは保留なので、iOS の列と節は再開するときの参考。

確かさは次の 3 つに分けて書く。

- 測った: このリポジトリのコードを動かして測った
- 公式: OS・ブラウザの公式の文書に書いてある
- 見込み: 測っていない。試作で確かめる

## まとめ

| 項目 | 今の Web | Android アプリ | iOS アプリ |
| --- | --- | --- | --- |
| 画面を閉じたあとの写真の送信 | 止まる。次に開いたときに続きから | 続く(WorkManager)。端末の再起動のあとも残る | 続く(バックグラウンドの URLSession)。本人がアプリを強制終了すると止まる |
| 画面を閉じたあとの写真の処理 | 止まる | 続けられる(WorkManager) | 始めた処理は続けられることがある(iOS 26 の BGContinuedProcessingTask)。OS が止めることもある |
| 圏外での起動 | できない(Service Worker が無い) | できる | できる |
| 記録が消える恐れ | ブラウザが消すことがある | アプリを消すまで残る | アプリを消すまで残る |
| 写真の処理の速さ | 約 2.8 秒 | 見込み: 複数のコアに分ければ縮む | 見込み: 同じ |
| カメラ | OS のカメラを呼ぶだけ | 枠の案内・ピント・露出を操れる | 同じ |
| 書き上がりの通知 | 無い | できる | できる |

## バックグラウンドの制約

### Web

- タブを閉じる・OS が止めると、送信も処理も止まる。今は写真を IndexedDB に置き、次に開いたときに続きから送る(`source/front/src/lib/photo/photoUploader.ts`)
- Background Sync・Background Fetch は一部のブラウザにしか無い(公式: MDN で「Limited availability」)。iPhone の Safari では当てにできない

### Android

- 送信と処理は WorkManager に任せる。仕事はアプリの再起動・端末の再起動をまたいで残り、電波がある時だけ動かす・失敗したらやり直す、を設定できる(公式)
- 1 枚は 2〜3MB で、短く、途切れてもやり直せる。公式の文書は、こういう送信には User-Initiated Data Transfer より WorkManager を勧めている
- dataSync のフォアグラウンドサービスは、Android 15 以降を対象にすると 24 時間で 6 時間まで(公式)。使わない

### iOS

- 送信はバックグラウンドの URLSession に任せる。OS の別のプロセスが送るので、アプリが止められても続く(公式)。メモリの中身でなく、ファイルを渡して送る形にする
- 本人がアプリの一覧から上へ払って終了すると、送信も取り消される(公式)。次に開いたときに続きから送る作りは、iOS でも要る
- 処理は、画面を開いている間に済ませるのを基本にする。BGContinuedProcessingTask(iOS 26 以降)は画面を閉じたあとも続けられるが、資源が足りないと OS が止める(公式)。画面をロックすると途中で切れるという報告が開発者フォーラムにある

### この作りにするとどう変わるか

今の送信は「受け付け → 元の写真を S3 へ → 表示の画像を S3 へ → 結果を書く」の順で、途中で止まると受け付けからやり直す。アプリでもこの順は変えない。S3 の署名付き URL は 1 時間で切れるので(`PHOTO_URL_EXPIRES_SECONDS`)、iOS で送信が先に延ばされて期限を過ぎたら、受け付けからやり直す。

## 処理の速さ

12MP の写真を PC で処理したときの内訳(測った)。

| 処理 | JavaScript | 比べたもの |
| --- | --- | --- |
| 全体 | 約 2.8 秒 | |
| 線分の検出 | 約 1.0 秒 | OpenCV(C++)で約 0.95 秒 |
| ノック探し(4 段) | 約 0.9 秒 | |

- 一番重い線分の検出は、C++ の OpenCV に替えても差がほとんど無い。言語を替えるだけでは速くならない
- アプリで速くなる見込みがあるのは次の所。どれも試作で測る
  - ノック探しの 4 段を、別々のコアで同時に回す
  - 写真の復号・縮小を OS の部品に任せる
  - GPU で色の変換とぼかしを行う。効果が足りないときだけ考える
- ノック探しは JavaScript のままでも作りを変えて減らせる。アプリを待たずに Web を速くできる
- iOS の Kotlin(Kotlin/Native)は JVM と別のコンパイラなので、画素を一つずつ触る処理の速さは Android と別に測る。遅ければ、その部分だけ Swift(Accelerate)に替える

## データの保存

### Web

- 点数は localStorage、写真は IndexedDB に置く。どちらも既定は「best-effort」で、ブラウザが消すことがある(公式: WebKit)
- Safari は、7 日間そのサイトを触らないと、スクリプトが書いた保存を消す。ホーム画面に追加した Web アプリは対象の外(公式: WebKit)
- `navigator.storage.persist()` で消されにくくできる。今は呼んでいない

### アプリ

- 点数・日記・送り待ちは SQLite(Room)、写真はアプリ専用のフォルダに置く。アプリを消すまで残る
- Room は Kotlin Multiplatform で Android・iOS の両方に使える(公式)
- 読んだ記録も手元に残すので、圏外でもスコア・統計・日記を見返せる
- アプリを消すと、まだ送っていない記録も消える。送り待ちがあることは、画面に出し続ける

## データの送受信

| 項目 | 今の Web | アプリ |
| --- | --- | --- |
| 点数の保存 | 終了のときに `PUT /games/sheet`。失敗したら本人が押し直す | 手元に保存してすぐ次へ進む。送信は裏でやり直す |
| 二重の保存 | `client_key` で防いでいる | 同じ仕組みをそのまま使う |
| 読み込み | 画面を開くたびに API を読む | 手元のものをすぐ出し、裏で差分を読む |
| API が冷えているとき | 1 分ごとに `/warm-up` を叩いて温める | 待たせないので、温めなくてよい |
| AI コメントの書き上がり | 画面を開いている間だけポーリングする | プッシュ通知で知らせる |

## Web のままでも良くできること

アプリができるまでの間と、アプリを入れない人のために、次は Web でも値打ちがある。

1. Service Worker を入れて圏外でも起動できるようにし、`navigator.storage.persist()` で保存を守る
2. ノック探しを速くする

2 で直した計算は、そのままアプリへの移植の元になる。

## 出典

- [WorkManager](https://developer.android.com/develop/background-work/background-tasks/persistent)・[User-Initiated Data Transfer](https://developer.android.com/develop/background-work/background-tasks/uidt)・[フォアグラウンドサービスの時間の上限](https://developer.android.com/develop/background-work/services/fgs/timeout)
- [URLSessionConfiguration.background](https://developer.apple.com/documentation/foundation/urlsessionconfiguration/background(withidentifier:))・[BGContinuedProcessingTask](https://developer.apple.com/documentation/backgroundtasks/bgcontinuedprocessingtask)・[ロック中に切れるという報告](https://developer.apple.com/forums/thread/805554)
- [WebKit の保存の決まり](https://webkit.org/blog/14403/updates-to-storage-policy/)・[WebKit の 7 日の決まり](https://webkit.org/tracking-prevention/)
- [Background Synchronization API](https://developer.mozilla.org/en-US/docs/Web/API/Background_Synchronization_API)・[Background Fetch](https://developer.mozilla.org/en-US/docs/Web/API/BackgroundFetchManager/fetch)
- [Room の Kotlin Multiplatform 対応](https://developer.android.com/kotlin/multiplatform/room)

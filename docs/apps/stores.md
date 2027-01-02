# ストア・課金・開発環境

iOS アプリは保留なので、今いるのは Google Play の分だけ。App Store の分は、再開するときの参考。

決まりは変わるので、申し込む前に出典のページで確かめ直す。

## 費用

| 項目 | 額 |
| --- | --- |
| Google Play の登録 | 25 ドル(一度だけ) |
| Apple Developer Program | 99 ドル(毎年) |
| GitHub Actions(macOS を含む) | 0 ドル。公開リポジトリの標準のランナーは無料。非公開にすると macOS は 1 分 0.062 ドル |
| Mac と iPhone の実機 | 持っていない。iOS を再開するなら要る |

## 開発環境

- Android は Linux だけで、ビルド・エミュレータ・公開まで行える
- iOS は、アプリの最終のビルドとテストに Mac が要る。GitHub Actions の macOS で代わりにできるが、実機でのデバッグと画面の調整には手元の Mac が要る
- App Store Connect に上げるには、Xcode 26 以降と iOS 26 の SDK でのビルドが要る(2026-04-28 から)
- Google Play に新しく出すアプリは、Android 16(API 36)以上を対象にする(2026-08-31 から)
- Compose Multiplatform 1.13 は、minSdk 24(Android 7)以上・compileSdk 37.1 を求める

## 公開までの手順

### Google Play

- 2023-11-13 より後に作った個人のアカウントは、12 人以上が 14 日続けて参加したクローズドテストのあとで、製品版を申請できる。途中で抜けた人は数えない
- 法人のアカウントはこの決まりの外
- Play の外で配るアプリにも開発者の本人確認が求められる。2026-09-30 に一部の地域で始まり、2027 年に全世界へ広がる

### App Store

- TestFlight で外部の人 1 万人までに配れる。最初のビルドは審査を通す
- 12 人のような人数の決まりは無い

## 審査で要るもの

| 決まり | 今 | 足すもの |
| --- | --- | --- |
| アカウントの削除(両方) | 画面から消せる | アプリの画面に出す。Google Play は、アプリを入れていない人が削除を頼める Web のページも要る |
| 第三者の AI に送る前の同意(App Store 5.1.2) | 設定の画面で、送るもの・送り先を見せて同意を取っている | そのままアプリにも載せる |
| 利用者が投稿する内容(App Store 1.2) | 公開の範囲に、プロフィール・日記・スコアのコメントを出せる | 不適切な内容の絞り込み・通報・ブロック・連絡先。最初のバージョンで他人の内容を出さなければ後に回せる |
| ほかの会社のログイン(App Store 4.8) | 使っていない | 無し |
| プライバシーの申告(両方) | プライバシーポリシーがある | ストアの申告の項目。アプリが端末に置くもの・通知について、ポリシーに書き足す |

## 課金

今の決まりは、その月に使った回数で月額の段($1〜$5)が決まる後払い。`BILLING_ENABLED` は False で、まだだれにも請求していない。

### ストアの決まり

- アプリの中で AI の利用のようなデジタルの機能を売るときは、ストアの課金を使うのが基本(App Store 3.1.1、Google Play の Payments policy)
- Web で買ったサブスクをアプリでも使わせてよい。ただし App Store では、同じものをアプリの中でも買えるようにする(3.1.3(b))
- 日本では、スマホ新法に合わせ、アプリの中の別の決済や Web への案内もできる。App Store では、ストアの課金と並べて出す
- おひねりも、App Store ではアプリの中の課金で受ける形になる

### 手数料

| 道 | 手数料 |
| --- | --- |
| App Store(日本)の課金 | 小規模の事業者は 10% + 決済 5% |
| App Store(日本)から Web へ案内して売る | 小規模の事業者は 10%。Web の決済の手数料は別 |
| Google Play の自動更新のサブスク | 新しい料金の地域は 10% + 決済 5%。ほかの地域は 15% |
| Google Play(日本)で別の決済も並べる | 別の決済を選んだ分は 10% |

日本の Google Play に新しい料金がもう適用されているかは、確かめられていない。

### 今の料金との食い違い

- ストアのサブスクは、額を先に決めて前払いする。使った回数で月額が後から決まる今の形は、そのままでは載らない
- 合わせるなら、本人が回数の段を先に選ぶ形にする(例: 30 回まで $2)。届いたら止まり、上の段は本人が選び直す
- 手数料が 15% 引かれるので、段ごとに残る額を計算し直す

### 提案

最初のバージョンでは請求しない。課金を始めるときに、Web も含めて前払いの段に揃えるかを決める。

### アプリに入れてある枠

画面(AI のサブスク・組織が払うサブスク・おひねり・運営の収支)は Web と同じものを作ってあり、同じ API を呼ぶ(2027-01-02)。

- 端末での支払いは `billing/Billing.kt` のインターフェースを通す。画面は API に書く前にここを呼び、支払えたときだけ API に書く。今の実装(`NoBilling`)は何も請求せずに通す
- API が受け付けるのは `BILLING_ENABLED` の環境だけ。本番は False なので、本番のアプリではサブスクとおひねりの申し込みが出ない(すでにあるサブスクと請求の履歴だけが出る)
- `BILLING_ENABLED` を本番で True にする前に、`Billing` を Play Billing Library で実装して `AppContainer` に渡す。`NoBilling` のままだと、アプリから払わずに申し込めてしまう
- Play の課金は前払いなので、上の「今の料金との食い違い」を決めてからつなぐ

## 出典

- [Google Play のテストの決まり](https://support.google.com/googleplay/android-developer/answer/14151465)・[対象の API レベル](https://support.google.com/googleplay/android-developer/answer/11926878)・[アカウントの削除](https://support.google.com/googleplay/android-developer/answer/13327111)・[登録](https://support.google.com/googleplay/android-developer/answer/6112435)・[開発者の本人確認](https://developer.android.com/developer-verification)
- [Google Play の支払いの決まり](https://support.google.com/googleplay/android-developer/answer/9858738)・[手数料](https://support.google.com/googleplay/android-developer/answer/112622)・[別の決済の選択](https://support.google.com/googleplay/android-developer/answer/13821247)
- [App Review Guidelines](https://developer.apple.com/app-store/review/guidelines/)・[SDK の決まり](https://developer.apple.com/news/upcoming-requirements/)・[Apple Developer Program](https://developer.apple.com/programs/)・[TestFlight](https://developer.apple.com/testflight/)
- [日本での iOS の変更](https://www.apple.com/newsroom/2025/12/apple-announces-changes-to-ios-in-japan/)
- [Kotlin Multiplatform で Mac が要るとき](https://kotlinlang.org/docs/multiplatform/multiplatform-publish-lib-setup.html)・[GitHub Actions のランナーの料金](https://docs.github.com/en/billing/reference/actions-runner-pricing)

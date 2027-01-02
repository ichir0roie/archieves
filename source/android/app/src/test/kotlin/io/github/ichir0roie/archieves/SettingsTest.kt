package io.github.ichir0roie.archieves

import android.app.LocaleManager
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ichir0roie.archieves.api.ArchievesApi
import io.github.ichir0roie.archieves.auth.Auth
import io.github.ichir0roie.archieves.auth.TwoFactor
import io.github.ichir0roie.archieves.auth.TwoFactorResult
import io.github.ichir0roie.archieves.auth.TwoFactorSetup
import io.github.ichir0roie.archieves.billing.Billing
import io.github.ichir0roie.archieves.billing.Payment
import io.github.ichir0roie.archieves.data.InputSettings
import io.github.ichir0roie.archieves.ui.App
import io.github.ichir0roie.archieves.ui.ArchievesTheme
import io.github.ichir0roie.archieves.ui.settings.Documents
import io.github.ichir0roie.archieves.ui.settings.LocalDocuments
import io.github.ichir0roie.archieves.ui.settings.PickedDocument
import io.github.ichir0roie.archieves.ui.settings.SaveResult
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

private const val PLAN = """{"month":"2027-01","user_count":1,"uses":12,"max_usd":3,"total_usd":1,"is_ending":false}"""

private fun aiSetting(
    consented: Boolean,
    plan: String? = null,
    invoices: String = "[]",
    acceptsSubscription: Boolean = true,
) = """{"consented":$consented,"complimentary":false,"free_limit":10,"free_remaining":7,
    "organization_subscribes":false,"billing":{"accepts_subscription":$acceptsSubscription,
    "price":{"free_uses":10,"max_comments_per_day":5,"tiers":[{"max_uses":30,"monthly_usd":1},
        {"max_uses":100,"monthly_usd":3},{"max_uses":null,"monthly_usd":5}]},
    "plan":$plan,"invoices":$invoices}}"""

private fun finances(myTipUsd: Int = 0) =
    """{"months":[
        {"month":"2026-12","subscription_usd":12.0,"tip_usd":8.0,"ai_usd":4.25,"aws_usd":21.5,"fee_usd":0.0,
         "maintenance_usd":0.0,"balance_usd":-5.75},
        {"month":"2026-11","subscription_usd":30.0,"tip_usd":0.0,"ai_usd":6.0,"aws_usd":21.5,"fee_usd":0.0,
         "maintenance_usd":0.0,"balance_usd":2.5}],
        "accepts_tips":true,"my_tip_usd":$myTipUsd}"""

private const val TOKEN =
    """{"id":7,"name":"Claude Code","token_prefix":"arch_abc","created_at":"2027-01-02T01:00:00",
        "expires_at":"2099-02-01T01:00:00"}"""
private const val OLD_TOKEN =
    """{"id":3,"name":"古い PC","token_prefix":"arch_old","created_at":"2025-01-02T01:00:00",
        "expires_at":"2025-04-02T01:00:00"}"""

/** 支払いの代わり。呼ばれたことを覚え、決めた結果を返す */
private class FakeBilling : Billing {
    val calls = mutableListOf<String>()
    var result: Payment = Payment.Done

    override suspend fun payTip(amountUsd: Int) = result.also { calls += "tip $amountUsd" }

    override suspend fun subscribeAi(maxUsd: Int) = result.also { calls += "subscribe $maxUsd" }

    override suspend fun cancelAiSubscription() = result.also { calls += "cancel" }

    override suspend fun subscribeAiForOrganization(
        organizationId: Int,
        maxUsd: Int,
    ) = result.also { calls += "subscribe organization $organizationId $maxUsd" }

    override suspend fun cancelAiForOrganization(organizationId: Int) = result.also { calls += "cancel organization $organizationId" }
}

/** OS のファイルを選ぶ窓の代わり */
private class FakeDocuments : Documents {
    var saveResult = SaveResult.SAVED
    var savedName: String? = null
    var saved: String? = null
    var picked: PickedDocument? = null

    override suspend fun save(
        suggestedName: String,
        source: File,
    ): SaveResult {
        if (saveResult == SaveResult.SAVED) {
            savedName = suggestedName
            saved = source.readText()
        }
        return saveResult
    }

    override suspend fun pick() = picked
}

private class FakeTwoFactor : TwoFactor {
    var enabled = false

    override suspend fun isEnabled() = enabled

    override suspend fun startSetup() =
        TwoFactorSetup(
            secret = "JBSWY3DPEHPK3PXP",
            uri = "otpauth://totp/Archieves:archer@example.com?secret=JBSWY3DPEHPK3PXP&issuer=Archieves",
        )

    override suspend fun enable(code: String) =
        if (code == "123456") {
            enabled = true
            TwoFactorResult.DONE
        } else {
            TwoFactorResult.WRONG_CODE
        }

    override suspend fun disable(): Boolean {
        enabled = false
        return true
    }
}

/** 二段階認証を持つログイン(Cognito)の代わり */
private class FullAuth(
    private val base: FakeAuth,
    private val onDeleteUser: () -> Boolean,
) : Auth by base {
    override val twoFactor = FakeTwoFactor()

    override suspend fun deleteUser(): Boolean = onDeleteUser().also { if (it) base.signedIn = false }
}

/** 設定と、運営の収支 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = JAPANESE)
class SettingsTest : AppHarness() {
    private val billing = FakeBilling()
    private val documents = FakeDocuments()
    private val baseAuth = FakeAuth()

    /** ログインの利用者を消そうとしたときに、API の行がもう消してあったか */
    private var apiDeletedFirst: Boolean? = null
    private var deleteUserResult = true
    private val auth =
        FullAuth(baseAuth) {
            apiDeletedFirst = "DELETE users/me" in server.paths
            deleteUserResult
        }

    init {
        server.responses["users/me/ai"] = aiSetting(consented = false)
    }

    private fun open(
        auth: Auth = this.auth,
        more: String = "その他",
        settings: String = "設定",
    ) {
        app =
            AppContainer(
                auth = auth,
                api = ArchievesApi(server.engine, "https://example.com", auth::idToken),
                store = store,
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                clock = { now },
                billing = billing,
            )
        compose.setContent {
            ArchievesTheme {
                CompositionLocalProvider(LocalDocuments provides documents) { App(app) }
            }
        }
        tap(more)
        tap(settings)
    }

    /** 一覧の下の方の行は、画面に入るまで送ってから押す */
    private fun scrollTap(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(text).performScrollTo().performClick()
    }

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction())

    private fun dialogButton(text: String) = compose.onNode(hasText(text) and hasClickAction() and hasAnyAncestor(isDialog()))

    private fun tapDialogButton(text: String) {
        compose.waitUntil(10_000) {
            compose
                .onAllNodes(hasText(text) and hasClickAction() and hasAnyAncestor(isDialog()))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        dialogButton(text).performClick()
    }

    /** 画面に入っていなくても、出ていればよい(長い画面の下の方) */
    private fun present(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun scrollTapLabel(label: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription(label).performScrollTo().performClick()
    }

    private fun gone(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }
    }

    private fun startedActivity(): Intent {
        compose.waitForIdle()
        return shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
    }

    @Test
    fun `設定の一覧から、入力の設定を変えると端末に残る`() {
        open()
        see("アプリ")
        see("このサービスについて")
        screenshot("settings-list-ja")
        scrollTap("入力の設定")
        compose.onNodeWithText("左").performScrollTo().performClick()
        compose.onNodeWithText("上部にサイトを常に出す").performScrollTo().performClick()
        compose.waitUntil(10_000) { store.values[USER_ID to "input-settings"] == InputSettings(alwaysShowSight = true, leftHanded = true) }
        assertEquals(InputSettings(alwaysShowSight = true, leftHanded = true), app.inputSettings.value.value)
    }

    @Test
    fun `モックのログインには、二段階認証の行が無い`() {
        open(FakeAuth())
        see("プロフィール設定")
        compose.onNodeWithText("二段階認証").assertDoesNotExist()
    }

    @Test
    fun `言語を変えると、OS にアプリの言語として覚えさせる`() {
        open()
        scrollTap("言語")
        see("画面に出す言語を選びます。選んだ言語はこの端末に保存されます。")
        tap("English")
        val manager = RuntimeEnvironment.getApplication().getSystemService(LocaleManager::class.java)
        compose.waitUntil(10_000) { manager.applicationLocales.toLanguageTags() == "en" }
    }

    @Test
    fun `利用規約は、画面の言語の本文をブラウザで開く`() {
        open()
        scrollTap("利用規約")
        val intent = startedActivity()
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("https://github.com/ichir0roie/archieves/blob/main/legal/terms.ja.md", intent.dataString)
    }

    @Test
    fun `照準の目盛り帳へ移れる`() {
        server.responses["sight-marks"] = "[]"
        open()
        scrollTap("照準の目盛り帳")
        gone("このサービスについて")
        see("照準の目盛り帳")
    }

    @Test
    fun `AI の利用に同意して、取り消す`() {
        server.responses["PUT users/me/ai"] = aiSetting(consented = true)
        open()
        see("同意していません")
        scrollTap("AI の利用")
        see("毎月 10 回まで無料で使えます(今月はあと 7 回)。どちらも 1 回に数え、AI が書けなかったときは数えません。")
        // 同意していない人には、サブスクをまだ売らない
        compose.onNodeWithText("AI のサブスク").assertDoesNotExist()
        tap("同意して使う")
        see("送ることに同意しています。取り消すと、これからは送らず、AI も書きません。")
        assertEquals("""{"consented":true}""", server.bodyOf("PUT users/me/ai"))
        see("AI のサブスク")
        screenshot("settings-ai-ja")

        server.responses["PUT users/me/ai"] = aiSetting(consented = false)
        scrollTap("同意を取り消す")
        see("同意して使う")
        assertEquals("""{"consented":false}""", server.bodyOf("PUT users/me/ai"))
        // 支払いは通さない
        assertTrue(billing.calls.isEmpty())
    }

    @Test
    fun `AI の設定を読めなかったら知らせて、やり直せる`() {
        server.offline = true
        open()
        scrollTap("AI の利用")
        see("つながりませんでした。電波の届く所でやり直してください")
        server.offline = false
        tap("もう一度読み込む")
        see("同意して使う")
    }

    @Test
    fun `同意を保存できなかったら知らせる`() {
        open()
        scrollTap("AI の利用")
        see("同意して使う")
        server.failWith = HttpStatusCode.InternalServerError
        tap("同意して使う")
        see("完了できませんでした。しばらくしてからやり直してください")
        see("同意して使う")
    }

    @Test
    fun `サブスクは、支払いを済ませてから API に申し込む`() {
        server.responses["users/me/ai"] = aiSetting(consented = true)
        server.responses["PUT users/me/ai/subscription"] = aiSetting(consented = true, plan = PLAN)
        open()
        scrollTap("AI の利用")
        see("無料の分を使い切ったあとも使えます。月額は使った回数で決まり、$1 から、最大でも $5 です。")
        scrollTap("月額 $1 から申し込む")
        // 本人が選ぶまで、申し込めない
        dialogButton("申し込む").assertIsNotEnabled()
        present("回数には、無料の 10 回も入ります。使わない月も $1 かかります。")
        tap("月 100 回まで")
        screenshotWithWindows("settings-plan-dialog-ja")
        dialogButton("申し込む").assertIsEnabled().performClick()
        see("2027年1月の請求の見込み")
        assertEquals(listOf("subscribe 3"), billing.calls)
        assertEquals("""{"max_usd":3}""", server.bodyOf("PUT users/me/ai/subscription"))
        see("$3 (月 100 回まで)")
        see("12 回")
        see("月額の上限を変える")
    }

    @Test
    fun `支払いをやめたら何も変えず、支払えなかったら知らせる`() {
        server.responses["users/me/ai"] = aiSetting(consented = true)
        open()
        scrollTap("AI の利用")
        scrollTap("月額 $1 から申し込む")
        tap("回数の上限なし")

        billing.result = Payment.Cancelled
        dialogButton("申し込む").performClick()
        compose.waitUntil(10_000) { billing.calls == listOf("subscribe 5") }
        compose.waitForIdle()
        // 窓は開いたままで、選び直せる
        dialogButton("申し込む").assertIsEnabled()

        billing.result = Payment.Failed
        dialogButton("申し込む").performClick()
        see("支払いを完了できませんでした。何も変えていません")
        assertEquals(listOf("subscribe 5", "subscribe 5"), billing.calls)
        assertFalse("PUT users/me/ai/subscription" in server.paths)
    }

    @Test
    fun `サブスクを解約する`() {
        server.responses["users/me/ai"] =
            aiSetting(
                consented = true,
                plan = PLAN,
                invoices = """[{"month":"2026-12","user_count":1,"uses":42,"total_usd":3}]""",
            )
        server.responses["DELETE users/me/ai/subscription"] =
            aiSetting(consented = true, plan = PLAN.replace("\"is_ending\":false", "\"is_ending\":true"))
        open()
        scrollTap("AI の利用")
        see("これまでの請求")
        see("2026年12月")
        see("42 回")
        button("サブスクを解約する").performScrollTo().performClick()
        see("2027年1月の終わりで解約します。それまでは使えて、2027年1月の分は請求されます。")
        tapDialogButton("サブスクを解約する")
        see("解約しました。2027年1月の終わりまで使えます。")
        assertEquals(listOf("cancel"), billing.calls)
        assertTrue("DELETE users/me/ai/subscription" in server.paths)
        see("解約をやめて続ける")
        compose.onNodeWithText("サブスクを解約する").assertDoesNotExist()
    }

    @Test
    fun `運営の収支を見て、支払いを済ませてからおひねりを足す`() {
        server.responses["finances"] = finances()
        server.responses["POST users/me/tips"] = finances(myTipUsd = 10)
        open()
        scrollTap("運営の収支")
        see("2026年12月")
        see("$12")
        see("$8")
        see("-$4.25")
        see("足りなかった額")
        see("-$5.75")
        see("2026年11月")
        see("残った額")
        see("$2.50")
        screenshot("finances-ja")

        scrollTap("$10")
        see("今月の請求に、おひねり $10 を足します。")
        tap("おひねりを足す")
        present("今月のおひねり $10。ありがとうございます。")
        assertEquals(listOf("tip 10"), billing.calls)
        assertEquals("""{"amount_usd":10}""", server.bodyOf("POST users/me/tips"))
    }

    @Test
    fun `おひねりの支払いをやめたら、API に書かない`() {
        server.responses["finances"] = finances()
        billing.result = Payment.Cancelled
        open()
        scrollTap("運営の収支")
        scrollTap("$20")
        tap("おひねりを足す")
        compose.waitUntil(10_000) { billing.calls == listOf("tip 20") }
        compose.waitForIdle()
        assertFalse("POST users/me/tips" in server.paths)
    }

    @Test
    fun `収支を読めなかったら知らせて、やり直せる。公開した月が無ければそう出す`() {
        server.responses["finances"] = """{"months":[],"accepts_tips":false,"my_tip_usd":0}"""
        server.offline = true
        open()
        scrollTap("運営の収支")
        see("つながりませんでした。電波の届く所でやり直してください")
        server.offline = false
        tap("もう一度読み込む")
        see("公開した月はまだありません")
        // おひねりを受け付けていない間は、枠を出さない
        compose.onNodeWithText("おひねり").assertDoesNotExist()
    }

    @Test
    fun `トークンを発行して一度だけ見せ、失効させる`() {
        server.responses["access-tokens"] = "[$OLD_TOKEN]"
        server.responses["POST access-tokens"] = TOKEN.replace("}", ",\"token\":\"arch_abc_secret\"}")
        open()
        scrollTap("AI のトークン")
        see("古い PC")
        server.responses["access-tokens"] = "[$TOKEN,$OLD_TOKEN]"
        tap("30日")
        scrollTap("トークンを発行する")
        see("トークンを発行しました")
        assertEquals("""{"name":"Claude Code","expires_in_days":30}""", server.bodyOf("POST access-tokens"))
        present("arch_abc_secret")
        present("https://example.com/api/v1/mcp")
        present("https://example.com/api/v1/mcp/arch_abc_secret")
        present("ARCHIEVES_API_URL=https://example.com/api/v1")
        compose.onNodeWithText("トークンを発行しました").performScrollTo()
        screenshot("settings-token-issued-ja")

        scrollTapLabel("トークンをコピー")
        val clipboard = RuntimeEnvironment.getApplication().getSystemService(ClipboardManager::class.java)
        compose.waitUntil(10_000) { clipboard.primaryClip != null }
        assertEquals(
            "arch_abc_secret",
            clipboard.primaryClip
                ?.getItemAt(0)
                ?.text
                .toString(),
        )
        assertEquals(true, clipboard.primaryClipDescription?.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))

        scrollTapLabel("トークン入りの MCP の URLを共有")
        val shared = startedActivity().getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        assertEquals("https://example.com/api/v1/mcp/arch_abc_secret", shared?.getStringExtra(Intent.EXTRA_TEXT))

        scrollTap("閉じる")
        gone("arch_abc_secret")

        // 新しい順に並ぶ。期限の切れたものも出す
        compose.onNode(hasText("arch_old… · ", substring = true) and hasText(" · 期限切れ", substring = true)).assertExists()
        server.responses["access-tokens"] = "[$OLD_TOKEN]"
        server.responses["DELETE access-tokens/7"] = ""
        compose.onAllNodesWithText("失効させる")[0].performScrollTo().performClick()
        see("「Claude Code」を失効させます。このトークンを渡した AI は、もう記録を読めなくなります。")
        tapDialogButton("失効させる")
        compose.waitUntil(10_000) { compose.onAllNodesWithText("失効させる").fetchSemanticsNodes().size == 1 }
        assertTrue("DELETE access-tokens/7" in server.paths)
        present("古い PC")
    }

    @Test
    fun `トークンが無い・発行できる数を越えている`() {
        server.responses["access-tokens"] = "[]"
        open()
        scrollTap("AI のトークン")
        see("発行したトークンはありません。")
        server.failWith = HttpStatusCode.Conflict
        scrollTap("トークンを発行する")
        see("発行できるトークンの数を越えています。使っていないトークンを失効させてください。")
    }

    @Test
    fun `エクスポートしたファイルを、選んだ所に保存する`() {
        server.responses["export/records.db"] = "SQLite format 3 の中身"
        open()
        scrollTap("エクスポート")
        see("自分の記録(ゲーム・コメント・日記・目盛り帳・練習の目標)を SQLite のファイル (.db) でダウンロードします。写真は入りません。表と列の説明もファイルの中に入っているので、他のアプリや AI でも読めます。この画面のインポートで取り込み直せます。")
        tap("ダウンロード (.db)")
        see("保存しました")
        assertEquals("records.db", documents.savedName)
        assertEquals("SQLite format 3 の中身", documents.saved)
        // 保存先が決まるまで置いたファイルは、残さない
        assertTrue(File(RuntimeEnvironment.getApplication().cacheDir, "records").listFiles().isNullOrEmpty())
    }

    @Test
    fun `エクスポートを読めなかった・保存できなかったら知らせる`() {
        server.responses["export/records.db"] = "中身"
        documents.saveResult = SaveResult.FAILED
        open()
        scrollTap("エクスポート")
        tap("ダウンロード (.db)")
        see("選んだ所に保存できませんでした")

        server.failWith = HttpStatusCode.InternalServerError
        scrollTap("エクスポート")
        tap("ダウンロード (.db)")
        see("完了できませんでした。しばらくしてからやり直してください")
        assertNull(documents.saved)
    }

    @Test
    fun `選んだファイルをインポートする`() {
        server.responses["POST import"] = """{"games":2,"rounds":4,"ends":24,"points":144,"diaries":3,"sight_marks":5}"""
        documents.picked = PickedDocument("backup.db") { "SQLite の中身".byteInputStream() }
        open()
        scrollTap("インポート")
        see("MyTargets のバックアップ (.sqlite / .sqlite3 / .db) をアップロードすると、自分のゲームとしてインポートします。")
        // ファイルを選ぶまで、取り込めない
        button("インポート").assertIsNotEnabled()
        tap("archieves(このアプリ)")
        tap("ファイルを選択")
        see("backup.db")
        screenshot("settings-import-ja")
        button("インポート").performClick()
        see("インポートが完了しました")
        see("ゲーム 2 件 / ラウンド 4 件 / エンド 24 件 / 矢 144 本")
        see("日記 3 件 / 目盛り 5 件")
        val sent = server.bodyOf("POST import")
        assertTrue(sent, "name=\"source\"" in sent && "archieves" in sent)
        assertTrue(sent, "filename=\"backup.db\"" in sent)
        assertTrue(sent, "SQLite の中身" in sent)
        // ゲームを並べる画面に、読み直させる
        assertEquals(1, app.gamesChanged.value)
        see("ファイルを選択")
    }

    @Test
    fun `取り込めないファイルなら知らせて、選び直せる`() {
        documents.picked = PickedDocument("notes.txt") { "メモ".byteInputStream() }
        open()
        scrollTap("インポート")
        tap("ファイルを選択")
        see("notes.txt")
        server.failWith = HttpStatusCode.BadRequest
        button("インポート").performClick()
        see("このファイルは取り込めませんでした。エクスポート元とファイルを確かめてください")
        see("notes.txt")
        assertEquals(0, app.gamesChanged.value)
    }

    @Test
    fun `二段階認証を設定して、無効にする`() {
        open()
        see("無効")
        scrollTap("二段階認証")
        tap("二段階認証を設定する")
        see("JBSWY3DPEHPK3PXP")
        button("有効にする").assertIsNotEnabled()

        scrollTap("この端末の認証アプリで開く")
        assertEquals(
            "otpauth://totp/Archieves:archer@example.com?secret=JBSWY3DPEHPK3PXP&issuer=Archieves",
            startedActivity().dataString,
        )

        compose.onNodeWithText("6 桁のコード").performTextInput("000000")
        button("有効にする").performScrollTo().performClick()
        see("コードが違います。認証アプリの今のコードを入れてください。")
        screenshot("settings-two-factor-ja")
        compose.onNodeWithText("000000").performTextReplacement("123456")
        button("有効にする").performScrollTo().performClick()
        see("二段階認証は有効です。")
        assertTrue(auth.twoFactor.enabled)

        tap("無効にする")
        see("サインインのときに、パスワードだけを求めるようになります。")
        tapDialogButton("無効にする")
        see("二段階認証を設定する")
        assertFalse(auth.twoFactor.enabled)
    }

    @Test
    fun `アカウントの削除は、確かめてから API の行・ログインの利用者の順に消す`() {
        server.responses["DELETE users/me"] = ""
        store.values[USER_ID to "input-settings"] = InputSettings(leftHanded = true)
        open()
        scrollTap("アカウントを削除する")
        see(
            "アカウントと、これまでの記録・日記・コメント・意見箱に送ったものをすべて削除します。削除したものは戻せません。" +
                "残したい記録は、先にエクスポートしてください。\n\nアカウントとすべての記録を削除します。この操作は取り消せません。",
        )
        screenshotWithWindows("settings-delete-account-ja")
        // やめたら、何も消さない
        tap("キャンセル")
        compose.waitForIdle()
        assertFalse("DELETE users/me" in server.paths)

        scrollTap("アカウントを削除する")
        tap("削除")
        // サインインの画面に戻る
        see("メールアドレス")
        assertTrue("DELETE users/me" in server.paths)
        assertEquals(true, apiDeletedFirst)
        assertFalse(baseAuth.signedIn)
        // 端末に置いたものも捨てる
        assertTrue(store.values.keys.none { it.first == USER_ID })
    }

    @Test
    fun `アカウントを消せなかったら知らせて、サインインしたままにする`() {
        open()
        server.failWith = HttpStatusCode.InternalServerError
        scrollTap("アカウントを削除する")
        tap("削除")
        see("完了できませんでした。しばらくしてからやり直してください")
        // API の行を消せなかったら、ログインの利用者は消さない
        assertNull(apiDeletedFirst)
        assertTrue(baseAuth.signedIn)
        // 下に出た知らせが、いちばん下の行に被っている間は押せない
        gone("完了できませんでした。しばらくしてからやり直してください")

        // API の行は消せたが、ログインの利用者を消せなかった
        server.failWith = null
        server.responses["DELETE users/me"] = ""
        deleteUserResult = false
        scrollTap("アカウントを削除する")
        tap("削除")
        see("完了できませんでした。しばらくしてからやり直してください")
        assertEquals(true, apiDeletedFirst)
        assertTrue(baseAuth.signedIn)
    }

    @Test
    fun `サインアウトする`() {
        open()
        scrollTap("サインアウト")
        see("メールアドレス")
        assertFalse(baseAuth.signedIn)
    }

    @Test
    @Config(sdk = [36], qualifiers = ENGLISH_DARK)
    fun `英語・暗い色で出す`() {
        server.responses["users/me/ai"] = aiSetting(consented = true, plan = PLAN)
        server.responses["finances"] = finances(myTipUsd = 3)
        open(
            more = "More",
            settings = "Settings",
        )
        see("About this service")
        screenshot("settings-list-en-dark")
        scrollTap("Using AI")
        see("Expected bill for January 2027")
        see("12 uses")
        screenshot("settings-ai-en-dark")
        scrollTap("See our income and costs")
        see("December 2026")
        see("Shortfall")
        present("Your tips this month: $3. Thank you.")
        screenshot("finances-en-dark")
    }

    @Test
    fun `大きな文字でも崩れない`() {
        RuntimeEnvironment.setFontScale(1.6f)
        server.responses["users/me/ai"] = aiSetting(consented = true, plan = PLAN)
        open()
        screenshot("settings-list-large-font")
        scrollTap("AI の利用")
        see("AI のサブスク")
        screenshot("settings-ai-large-font")
    }
}

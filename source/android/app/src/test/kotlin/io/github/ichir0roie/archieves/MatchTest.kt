package io.github.ichir0roie.archieves

import android.app.Application
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import io.github.ichir0roie.archieves.api.ArchievesApi
import io.github.ichir0roie.archieves.ui.App
import io.github.ichir0roie.archieves.ui.ArchievesTheme
import io.github.ichir0roie.archieves.ui.QR_CODE_TAG
import io.github.ichir0roie.archieves.ui.QrCode
import io.github.ichir0roie.archieves.ui.match.LocalMatchScanner
import io.github.ichir0roie.archieves.ui.match.MatchScanner
import io.github.ichir0roie.archieves.ui.match.ScanResult
import io.github.ichir0roie.archieves.ui.match.matchIdFromQr
import io.github.ichir0roie.archieves.ui.match.matchShareUrl
import io.github.ichir0roie.archieves.ui.match.parseMatchId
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val MATCH_ID = "20270102-1-5-AB3CD7EF"
private const val MATCH_URL = "https://example.com/match?id=$MATCH_ID"
private const val LIST = "matches?skip=0&limit=50"
private const val MATCH_RANKING = "public/ranking?metric=total_score&match_id=$MATCH_ID"
private const val ARROWS = "合計 72本 (6本 × 6エンド × 2ラウンド)"
private const val LOAD_FAILED = "読み込めませんでした。しばらくしてからやり直してください"

private fun match(
    id: String = MATCH_ID,
    title: String? = "秋の記録会",
    description: String? = "70m ラウンド。9 時に集合",
    organizedByMe: Boolean = true,
    myGameCount: Int = 1,
    result: String? = null,
) = """{"game_size":2,"round_size":6,"end_size":6,"id":"$id","held_at":"2027-01-02T00:30:00Z",
    "title":${title?.let { "\"$it\"" }},"description":${description?.let { "\"$it\"" }},
    "organizer":{"id":9,"name":"主催 太郎","profile_visible":true},"game_count":3,
    "organized_by_me":$organizedByMe,"my_game_count":$myGameCount${result?.let { ",\"result\":$it" }.orEmpty()}}"""

private fun entry(
    rank: Int,
    gameId: Int,
    userId: Int,
    name: String,
    total: Int,
    profileVisible: Boolean = true,
) = """{"rank":$rank,"game_id":$gameId,"user":{"id":$userId,"name":"$name","profile_visible":$profileVisible},
    "bow_type":"recurve","distance_m":70,"total_score":$total,"arrow_count":72,"x_count":2,"ten_count":5,
    "miss_count":1,"point_average":8.5,"deviation_score":55.25}"""

private const val NO_RESULT =
    """{"statistics":{"count":0,"average":null,"standard_deviation":null,"median":null,"max":null,"min":null},"entries":[]}"""

private val RESULT =
    """{"statistics":{"count":3,"average":601.3,"standard_deviation":12.0,"median":600.0,"max":620,"min":584},
    "entries":[${entry(1, 11, 2, "弓野 引", 620)},${entry(2, 3, 1, "的場 射子", 600)},
        ${entry(3, 12, 4, "非公開 花子", 584, profileVisible = false)}]}"""

/** 試合(一覧・作る・概要と結果・QR とコードでの共有と参加) */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = JAPANESE)
class MatchTest : AppHarness() {
    /** QR の読み取りの代わり。読んだことにする結果を入れる */
    private var scanned: ScanResult = ScanResult.Cancelled
    private var scans = 0

    private val application: Application get() = ApplicationProvider.getApplicationContext()

    /** 土台の start と同じ組み立てに、偽の読み取りを足す */
    private fun startApp() {
        val auth = FakeAuth()
        app =
            AppContainer(
                auth = auth,
                api = ArchievesApi(server.engine, "https://example.com", auth::idToken),
                store = store,
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                clock = { now },
                newClientKey = { "client-key-1" },
            )
        val scanner =
            MatchScanner {
                scans++
                scanned
            }
        compose.setContent {
            CompositionLocalProvider(LocalMatchScanner provides scanner) {
                ArchievesTheme { App(app) }
            }
        }
    }

    private fun openList(list: String = "[${match()}]") {
        server.responses[LIST] = list
        startApp()
        tap("その他")
        tap("試合")
        see("QR で参加")
    }

    private fun openMatch(detail: String = match(result = RESULT)) {
        server.responses["matches/$MATCH_ID"] = detail
        openList()
        tap("秋の記録会")
        see("この試合に参加")
    }

    /** 一覧を、その文の行まで送る(コードの欄も送れるものに数えられるので、一覧だけを指す) */
    private fun scrollTo(text: String) {
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text))
    }

    private fun gone(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }
    }

    private fun top(text: String): Float =
        compose
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .positionInRoot.y

    /** 画面に描いた QR を、読み取り機と同じやり方で読む */
    private fun decodeQr(image: ImageBitmap): String {
        val bitmap = image.asAndroidBitmap()
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
        return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text
    }

    @Test
    fun `試合が無ければ、まだ無いことを知らせる`() {
        openList("[]")
        see("まだ試合はありません")
        screenshot("match-list-empty-ja")
    }

    @Test
    fun `一覧は、主催と参加の印・数を出し、続きを読める`() {
        val others = (1..49).joinToString(",") { match(id = "20261201-2-$it-XY9ZK2MN", title = "練習会 $it", description = null, organizedByMe = false, myGameCount = 0) }
        server.responses["matches?skip=50&limit=50"] =
            "[${match(id = "20260101-2-99-XY9ZK2MN", title = null, description = null, organizedByMe = false, myGameCount = 2)}]"
        openList("[${match()},$others]")
        see("秋の記録会")
        see("主催")
        see("参加・自分のゲーム 1")
        see("70m ラウンド。9 時に集合")
        assertTrue(compose.onAllNodesWithText("$ARROWS / 3 ゲーム / 主催 太郎").fetchSemanticsNodes().isNotEmpty())
        screenshot("match-list-ja")

        scrollTo("もっと読む")
        tap("もっと読む")
        compose.waitUntil(10_000) { "matches?skip=50&limit=50" in server.paths }
        // タイトルの無い試合は、コードで出す
        scrollTo("試合 20260101-2-99-XY9ZK2MN")
        see("参加・自分のゲーム 2")
        assertTrue(compose.onAllNodesWithText("もっと読む").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `一覧を読めなければ知らせ、やり直せる`() {
        server.failWith = HttpStatusCode.InternalServerError
        server.responses[LIST] = "[${match()}]"
        startApp()
        tap("その他")
        tap("試合")
        see(LOAD_FAILED)
        server.failWith = null
        tap("もう一度読み込む")
        see("秋の記録会")
    }

    @Test
    fun `試合を作ると、タイトルと揃える数を送って、試合の画面へ移る`() {
        server.responses["POST matches"] = match(myGameCount = 0)
        server.responses["matches/$MATCH_ID"] = match(myGameCount = 0, result = NO_RESULT)
        openList("[]")
        tap("試合を作る")
        see("揃える数")
        compose.onNodeWithText("タイトル").performTextInput(" 秋の記録会 ")
        compose.onNodeWithText("内容").performTextInput("70m ラウンド。9 時に集合")
        compose.onNodeWithText("1エンドの矢数").performTextReplacement("6")
        compose.onNodeWithText("エンド数").performTextReplacement("6")
        compose.onNodeWithText("ラウンド数").performTextReplacement("2")
        see(ARROWS)
        screenshot("match-new-ja")
        tap("作る")

        see("この試合に参加")
        see("まだ記録がありません")
        assertEquals(
            """{"title":"秋の記録会","description":"70m ラウンド。9 時に集合","game_size":2,"round_size":6,"end_size":6}""",
            server.bodyOf("POST matches"),
        )
        // 戻るで、作る画面には戻らない
        tapLabel("戻る")
        see("QR で参加")
    }

    @Test
    fun `数が読めない間は作れず、作れなければ知らせて画面に残る`() {
        server.responses["POST matches"] = match(myGameCount = 0)
        server.responses["matches/$MATCH_ID"] = match(myGameCount = 0, result = NO_RESULT)
        openList("[]")
        tap("試合を作る")
        compose.onNodeWithText("エンド数").performTextReplacement("")
        compose.onNodeWithText("作る").assertIsNotEnabled()
        compose.onNodeWithText("エンド数").performTextReplacement("6")

        server.failWith = HttpStatusCode.InternalServerError
        tap("作る")
        see("試合を作れませんでした。しばらくしてからやり直してください")
        server.failWith = null
        // タイトル・内容は省ける
        tap("作る")
        see("この試合に参加")
        assertTrue(server.bodyOf("POST matches").startsWith("""{"title":"","description":"","""))
    }

    @Test
    fun `作った人の試合は、概要と結果を順位の順に出し、編集・削除を選べる`() {
        openMatch()
        see("試合 $MATCH_ID")
        see("3 ゲーム")
        see("主催 太郎")
        see("70m ラウンド。9 時に集合")
        see(ARROWS)
        see("601.3")
        see("12")
        screenshot("match-detail-owner-ja")

        scrollTo("同点は 10(X を含む)と X の本数の多い順")
        assertTrue(top("弓野 引") < top("的場 射子"))
        assertTrue(top("的場 射子") < top("非公開 花子"))
        compose.onNodeWithContentDescription("2位", useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("合計点 620", useUnmergedTree = true).assertExists()
        assertEquals(3, compose.onAllNodesWithText("偏差値 55.3", useUnmergedTree = true).fetchSemanticsNodes().size)

        tapLabel("試合の操作")
        see("試合を編集")
        see("試合を削除")
    }

    @Test
    @Config(qualifiers = ENGLISH_DARK)
    fun `参加した人には編集・削除を出さず、自分の行から自分のスコアへ行ける`() {
        server.responses["matches/$MATCH_ID"] = match(organizedByMe = false, result = RESULT)
        server.responses[LIST] = "[${match(organizedByMe = false)}]"
        startApp()
        tap("More")
        tap("Matches")
        tap("秋の記録会")
        see("Join this match")
        assertTrue(compose.onAllNodesWithContentDescription("Match actions").fetchSemanticsNodes().isEmpty())
        screenshot("match-detail-en-dark")

        scrollTo("的場 射子")
        tap("的場 射子")
        see("風が強かった")
    }

    @Test
    fun `ほかの人の行は、公開している人だけプロフィールへ行ける`() {
        openMatch(match(organizedByMe = false, result = RESULT))
        scrollTo("非公開 花子")
        tap("非公開 花子")
        see("この試合に参加")
        tap("弓野 引")
        compose.waitUntil(10_000) { "public/users/2/profile" in server.paths }
    }

    @Test
    fun `ほかの画面から戻ると、増えた記録を読み直す`() {
        openMatch(match(result = NO_RESULT))
        see("まだ記録がありません")
        server.responses["matches/$MATCH_ID"] = match(result = RESULT)
        tap("この試合に参加")
        see("試合のゲームを開始")
        tapLabel("戻る")
        see("弓野 引")
    }

    @Test
    fun `参加は、数を試合のものに固めた設定へ進み、試合のゲームを始める`() {
        openMatch()
        tap("この試合に参加")
        see("秋の記録会に参加")
        see("試合で揃える数")
        compose.onNodeWithText("1エンドの矢数").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("ラウンド数").performScrollTo().assertIsNotEnabled()
        tap("試合のゲームを開始")
        see("ラウンド 1/2")
        val sheet = checkNotNull(store.drafts[USER_ID]).sheet
        assertEquals(MATCH_ID, sheet.matchId)
        assertEquals(2, sheet.gameSize)

        // 試合の画面へ戻っても、入力の途中のゲームを続けられる
        tapLabel("閉じる")
        see("入力の途中のゲームがあります")
        tap("続ける")
        see("ラウンド 1/2")
    }

    @Test
    fun `QR・コードは、Web の試合の URL を QR と共有の文にする`() {
        openMatch()
        tap("QR・コード")
        see(MATCH_ID)
        see(MATCH_URL)
        compose.onNodeWithContentDescription("試合に参加する URL の QR コード").assertExists()
        assertEquals(MATCH_URL, decodeQr(compose.onNodeWithTag(QR_CODE_TAG).captureToImage()))
        screenshotWithWindows("match-share-ja")

        tap("コードをコピー")
        see("コピーしました")
        val clipboard = application.getSystemService(ClipboardManager::class.java)
        assertEquals(MATCH_ID, clipboard.primaryClip?.getItemAt(0)?.text.toString())
        tap("URL をコピー")
        compose.waitUntil(10_000) { clipboard.primaryClip?.getItemAt(0)?.text.toString() == MATCH_URL }

        tap("共有")
        val chooser = shadowOf(application).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val send = checkNotNull(chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java))
        assertEquals(MATCH_URL, send.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals("秋の記録会", send.getStringExtra(Intent.EXTRA_TITLE))
    }

    @Test
    @Config(qualifiers = ENGLISH_DARK)
    fun `QR は、ダークテーマでも白地に黒で描き、読み取れる`() {
        compose.setContent {
            ArchievesTheme {
                QrCode(
                    text = MATCH_URL,
                    description = "QR",
                    modifier = Modifier.size(200.dp),
                )
            }
        }
        val image = compose.onNodeWithTag(QR_CODE_TAG).captureToImage()
        assertEquals(MATCH_URL, decodeQr(image))
        // 周りの余白は白
        assertEquals(0xFFFFFFFF.toInt(), image.asAndroidBitmap().getPixel(2, 2))
    }

    @Test
    fun `QR を読むと、その試合の参加の設定へ進む`() {
        server.responses["matches/$MATCH_ID"] = match(result = RESULT)
        // ほかのサーバーで作った QR・小文字でも、コードが同じなら同じ試合
        scanned = ScanResult.Read("https://dev.example.net/match?id=${MATCH_ID.lowercase()}")
        openList()
        tap("QR で参加")
        see("秋の記録会に参加")
        see("試合のゲームを開始")
    }

    @Test
    fun `試合のものでない QR は知らせ、読まずに閉じたら何も出さない`() {
        scanned = ScanResult.Read("https://example.com/score-share?ids=3")
        openList()
        tap("QR で参加")
        see("試合の QR ではありません")

        scanned = ScanResult.Cancelled
        tap("QR で参加")
        gone("試合の QR ではありません")
        assertEquals(2, scans)
        see("QR で参加")
    }

    @Test
    fun `読み取りを始められなければ知らせ、コードを打って開ける`() {
        server.responses["matches/$MATCH_ID"] = match(result = RESULT)
        scanned = ScanResult.Unavailable
        openList()
        tap("QR で参加")
        see("QR の読み取りを始められませんでした。少し待ってやり直すか、コードで開きます")
        screenshot("match-scan-unavailable-ja")

        // 打ち写しの揺れ(小文字・空白)は許す
        compose.onNodeWithText("試合のコード").performTextInput(" 20270102-1-5-ab3cd7ef ")
        tap("開く")
        see("この試合に参加")
    }

    @Test
    fun `コードの欄は、読めるコードか参加の URL を入れるまで開けない`() {
        server.responses["matches/$MATCH_ID"] = match(result = RESULT)
        openList()
        compose.onNodeWithText("開く").assertIsNotEnabled()
        compose.onNodeWithText("試合のコード").performTextInput("abc")
        compose.onNodeWithText("開く").assertIsNotEnabled()
        compose.onNodeWithText("試合のコード").performTextReplacement("https://example.com/match")
        compose.onNodeWithText("開く").assertIsNotEnabled()
        compose.onNodeWithText("試合のコード").performTextReplacement(MATCH_URL)
        compose.onNodeWithText("開く").assertIsEnabled()
        tap("開く")
        see("この試合に参加")
    }

    @Test
    fun `無い試合は、無いことを知らせて一覧へ戻せる`() {
        openList()
        compose.onNodeWithText("試合のコード").performTextInput("20270101-3-7-ZZZZZZZZ")
        tap("開く")
        see("その試合はありません")
        assertTrue(compose.onAllNodesWithText("この試合に参加").fetchSemanticsNodes().isEmpty())
        screenshot("match-not-found-ja")
        tap("試合一覧へ")
        see("QR で参加")
        // コードの打ち違いは、エラーの集積に送らない
        assertFalse(server.requests.any { it.path == "error-reports" && "matches/" in it.body })
    }

    @Test
    fun `試合を読めなければ知らせ、やり直せる`() {
        server.responses["matches/$MATCH_ID"] = match(result = RESULT)
        openList()
        server.failWith = HttpStatusCode.InternalServerError
        tap("秋の記録会")
        see(LOAD_FAILED)
        server.failWith = null
        tap("もう一度読み込む")
        see("この試合に参加")
    }

    @Test
    fun `編集は、タイトルと内容だけを送り、送れなければ窓に残して知らせる`() {
        server.responses["PATCH matches/$MATCH_ID"] = match(title = "冬の記録会", description = null)
        openMatch()
        tapLabel("試合の操作")
        tap("試合を編集")
        compose.onNodeWithText("タイトル").performTextReplacement("冬の記録会 ")
        compose.onNodeWithText("内容").performTextReplacement("")
        screenshotWithWindows("match-edit-ja")

        server.failWith = HttpStatusCode.InternalServerError
        tap("保存")
        see("保存できませんでした。しばらくしてからやり直してください")
        server.failWith = null
        server.responses["matches/$MATCH_ID"] = match(title = "冬の記録会", description = null, result = RESULT)
        tap("保存")
        gone("試合を編集")
        assertEquals("""{"title":"冬の記録会","description":""}""", server.bodyOf("PATCH matches/$MATCH_ID"))
        see("冬の記録会")
        assertTrue(compose.onAllNodesWithText("70m ラウンド。9 時に集合").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `削除は、確かめてから消して一覧へ戻る`() {
        server.responses["DELETE matches/$MATCH_ID"] = ""
        openMatch()
        tapLabel("試合の操作")
        tap("試合を削除")
        see("「秋の記録会」を削除します。参加した人のゲームは消えず、試合から外れて残ります。元に戻せません")
        tap("キャンセル")
        assertFalse("DELETE matches/$MATCH_ID" in server.paths)

        tapLabel("試合の操作")
        tap("試合を削除")
        server.failWith = HttpStatusCode.InternalServerError
        tap("削除")
        see("削除できませんでした。しばらくしてからやり直してください")
        server.failWith = null

        server.responses[LIST] = "[]"
        tapLabel("試合の操作")
        tap("試合を削除")
        tap("削除")
        see("まだ試合はありません")
        assertEquals(2, server.paths.count { it == "DELETE matches/$MATCH_ID" })
    }

    @Test
    fun `ランキングで見るは、その試合で絞ったランキングを開く`() {
        server.responses[MATCH_RANKING] = "[]"
        openMatch()
        tap("ランキングで見る")
        see("試合 $MATCH_ID のみ")
        assertTrue(MATCH_RANKING in server.paths)
    }

    @Test
    fun `コードは、打ち写しの揺れを直して読み、読めないものは弾く`() {
        assertEquals(MATCH_ID, parseMatchId(" 20270102-1-5-ab3cd7ef\n"))
        // 全角で打ったコード
        assertEquals("AB3CD7EF", parseMatchId("ａｂ３ｃｄ７ｅｆ"))
        assertNull(parseMatchId("AB3CD7E"))
        assertNull(parseMatchId("AB3CD7EF-"))
        assertNull(parseMatchId("AB3C_D7EF"))
        assertNull(parseMatchId("A".repeat(65)))
        assertNull(parseMatchId(null))
    }

    @Test
    fun `QR の文字は、参加の URL でもコードだけでも読む`() {
        assertEquals(MATCH_ID, matchIdFromQr(MATCH_URL))
        assertEquals(MATCH_ID, matchIdFromQr("http://127.0.0.1:3000/match?from=qr&id=$MATCH_ID#top"))
        assertEquals(MATCH_ID, matchIdFromQr(MATCH_ID))
        assertEquals("AB3CD7EF", matchIdFromQr("https://example.com/match?id=ab3c%20d7ef"))
        assertNull(matchIdFromQr("https://example.com/match"))
        assertNull(matchIdFromQr("https://example.com/match?id="))
        assertNull(matchIdFromQr("https://example.com/match?id=%zz"))
        assertNull(matchIdFromQr("WIFI:S:dojo;T:WPA;P:12345678;;"))
        assertNull(matchIdFromQr(""))
    }

    @Test
    fun `共有の URL は、Web の試合の画面を指す`() {
        assertEquals(MATCH_URL, matchShareUrl("https://example.com", MATCH_ID))
        assertEquals(MATCH_URL, matchShareUrl("https://example.com/", MATCH_ID))
    }
}

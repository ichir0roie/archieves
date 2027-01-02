package io.github.ichir0roie.archieves

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.ktor.http.HttpStatusCode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.TimeZone

private fun diary(
    id: Int,
    createdAt: String,
    body: String,
) = """{"id":$id,"user_id":1,"body":"$body","created_at":"$createdAt"}"""

private val DIARY_1 = diary(1, "2026-11-03T01:30:00Z", "押し手が落ちる")
private val DIARY_2 = diary(2, "2026-12-20T09:05:00Z", "リリースで力んだ")
private val DIARY_3 = diary(3, "2026-12-27T10:00:00Z", "風が強く、左に流れた")
private val DIARY_4 = diary(4, "2025-05-03T03:00:00Z", "初めての 70m")

private const val DRAFT_KEY = "diary-draft"
private const val COLLAPSED_KEY = "diary-log-collapsed"

/** 日記を書く画面と、日記の一覧 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = JAPANESE)
class DiaryTest : AppHarness() {
    private val zone = TimeZone.getDefault()

    private val draft: Any? get() = store.values[USER_ID to DRAFT_KEY]

    @Before
    fun setUp() {
        // 日時は手元の時刻で出すので、回す機械の時間帯に左右されないようにする
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))
        server.responses["diaries?limit=10"] = "[$DIARY_3,$DIARY_2]"
        server.responses["diaries/years"] = "[2026,2025]"
        server.responses["diaries?year=2026"] = "[$DIARY_3,$DIARY_2,$DIARY_1]"
        server.responses["diaries?year=2025"] = "[$DIARY_4]"
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(zone)
    }

    /** 下のバーの行き先を押す。ほかの所に同じ語があっても、バーの方を押す */
    private fun tapTab(label: String) {
        val tab = hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        compose.waitUntil(10_000) { compose.onAllNodes(tab).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(tab).performClick()
    }

    private fun gone(text: String) = compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }

    private fun openDiary() {
        tapTab("日記")
        see("直近の日記")
    }

    private fun openList() {
        openDiary()
        tapLabel("日記一覧へ")
        see("2026年")
    }

    /** 書く欄(直す窓を開いていないときの、ただ一つの欄) */
    private fun write(text: String) = compose.onNode(hasSetTextAction()).performTextInput(text)

    /** その本文の日記の「編集」を押す。並びは新しい順 */
    private fun edit(index: Int) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText("編集").fetchSemanticsNodes().size > index }
        compose.onAllNodesWithText("編集")[index].performClick()
        see("日記を編集")
    }

    private fun requestsOf(path: String) = server.paths.count { it == path }

    @Test
    fun `日記を書いて送ると、直近に出て、書きかけが消える`() {
        server.responses["POST diaries"] = diary(5, "2027-01-02T01:00:00Z", "今日は 50m を 72 本")
        start()
        openDiary()
        see("風が強く、左に流れた")
        see("2026/12/27 19:00")
        compose.onNodeWithText("書く").assertIsNotEnabled()

        write("  今日は 50m を 72 本\n")
        compose.waitUntil(10_000) { draft == "  今日は 50m を 72 本\n" }
        screenshot("diary-ja")

        server.responses["diaries?limit=10"] = "[${diary(5, "2027-01-02T01:00:00Z", "今日は 50m を 72 本")},$DIARY_3,$DIARY_2]"
        tap("書く")
        see("2027/01/02 10:00")
        // 前後の空白と改行は送らない
        assertEquals("""{"body":"今日は 50m を 72 本"}""", server.bodyOf("POST diaries"))
        // 欄は空に戻り、本文は直近の一件だけに出る
        compose.onAllNodesWithText("今日は 50m を 72 本").assertCountEquals(1)
        compose.onNodeWithText("書く").assertIsNotEnabled()
        compose.waitUntil(10_000) { draft == "" }
    }

    @Test
    fun `書きかけは、画面を離れても、アプリを開き直しても残る`() {
        // 前にアプリを閉じたときの書きかけ
        store.values[USER_ID to DRAFT_KEY] = "朝の練習。"
        start()
        openDiary()
        see("朝の練習。")
        write("肩が上がる")
        compose.waitUntil(10_000) { draft == "朝の練習。肩が上がる" }

        tapTab("ホーム")
        gone("直近の日記")
        openDiary()
        compose.onNode(hasSetTextAction() and hasText("肩が上がる", substring = true)).assertExists()
        compose.onNodeWithText("書く").assertIsEnabled()
        assertFalse("POST diaries" in server.paths)
    }

    @Test
    fun `送れなかったら知らせて、書いた文を残す`() {
        start()
        openDiary()
        see("風が強く、左に流れた")
        write("送れない日記")
        server.failWith = HttpStatusCode.InternalServerError
        tap("書く")
        see("送信できませんでした。しばらくしてからやり直してください")
        compose.onNode(hasSetTextAction() and hasText("送れない日記")).assertExists()
        assertEquals("送れない日記", draft)

        server.failWith = null
        server.offline = true
        tap("書く")
        see("つながりませんでした。電波の届く所でやり直してください")
        assertEquals("送れない日記", draft)
    }

    @Test
    fun `まだ日記が無い`() {
        server.responses["diaries?limit=10"] = "[]"
        server.responses["diaries/years"] = "[]"
        start()
        openDiary()
        see("まだ日記はありません")
        tapLabel("日記一覧へ")
        see("日記一覧")
        see("まだ日記はありません")
        assertFalse(server.paths.any { it.startsWith("diaries?year=") })
    }

    @Test
    fun `直近を読めなかったら知らせて、やり直せる`() {
        server.offline = true
        start()
        openDiary()
        see("つながりませんでした。電波の届く所でやり直してください")
        server.offline = false
        tap("もう一度読み込む")
        see("風が強く、左に流れた")
    }

    @Test
    fun `直近の日記を直す`() {
        server.responses["PATCH diaries/3"] = diary(3, "2026-12-27T10:00:00Z", "風が強く、右に流れた")
        start()
        openDiary()
        edit(0)
        // 変えていない・空のうちは保存できない
        compose.onNodeWithText("保存").assertIsNotEnabled()
        val field = hasSetTextAction() and hasText("風が強く、左に流れた")
        compose.onNode(field).performTextReplacement("   ")
        compose.onNodeWithText("保存").assertIsNotEnabled()
        compose.onNode(hasSetTextAction() and hasText("   ")).performTextReplacement(" 風が強く、右に流れた ")
        compose.onNodeWithText("保存").assertIsEnabled()
        screenshot("diary-edit-ja")

        server.responses["diaries?limit=10"] = "[${diary(3, "2026-12-27T10:00:00Z", "風が強く、右に流れた")},$DIARY_2]"
        tap("保存")
        see("風が強く、右に流れた")
        assertEquals("""{"body":"風が強く、右に流れた"}""", server.bodyOf("PATCH diaries/3"))
        compose.onAllNodesWithText("日記を編集").assertCountEquals(0)
        assertEquals(2, requestsOf("diaries?limit=10"))
    }

    @Test
    fun `直せなかったら、直した文を残して知らせる`() {
        start()
        openDiary()
        edit(0)
        compose.onNode(hasSetTextAction() and hasText("風が強く、左に流れた")).performTextReplacement("直せない")
        server.failWith = HttpStatusCode.NotFound
        tap("保存")
        see("見つかりませんでした。消されたか、見られない設定になっています")
        compose.onNode(hasSetTextAction() and hasText("直せない")).assertExists()

        tap("キャンセル")
        gone("日記を編集")
        see("風が強く、左に流れた")
    }

    @Test
    fun `一覧を年ごとに見て、月を閉じる`() {
        start()
        openList()
        see("日記一覧")
        see("12月")
        see("2件")
        see("27日 19:00")
        see("20日 18:05")
        see("11月")
        see("1件")
        see("押し手が落ちる")
        compose.onNodeWithText("次の年").assertIsNotEnabled()
        screenshot("diary-list-ja")

        tap("12月")
        gone("リリースで力んだ")
        see("押し手が落ちる")
        assertEquals(listOf("2026-12"), store.values[USER_ID to COLLAPSED_KEY])
        tap("全部閉じる")
        gone("押し手が落ちる")
        assertEquals(listOf("2026-12", "2026-11"), store.values[USER_ID to COLLAPSED_KEY])
        tap("全部開く")
        see("リリースで力んだ")
        assertEquals(emptyList<String>(), store.values[USER_ID to COLLAPSED_KEY])

        tap("前の年")
        see("2025年")
        see("5月")
        see("初めての 70m")
        compose.onNodeWithText("前の年").assertIsNotEnabled()
    }

    @Test
    fun `前に閉じた月は、閉じたまま出る`() {
        store.values[USER_ID to COLLAPSED_KEY] = listOf("2026-12")
        start()
        openList()
        see("押し手が落ちる")
        compose.onAllNodesWithText("リリースで力んだ").assertCountEquals(0)
    }

    @Test
    fun `一覧で日記を消すと、直近も読み直す`() {
        server.responses["DELETE diaries/2"] = ""
        start()
        openList()
        edit(1)
        tapLabel("削除")
        see("この日記を削除します。削除した日記は元に戻せません。")
        // やめると、直す窓に戻る
        tap("キャンセル")
        see("日記を編集")
        assertFalse("DELETE diaries/2" in server.paths)

        tapLabel("削除")
        see("日記を削除")
        server.responses["diaries?year=2026"] = "[$DIARY_3,$DIARY_1]"
        server.responses["diaries?limit=10"] = "[$DIARY_3,$DIARY_1]"
        tap("削除")
        gone("リリースで力んだ")
        assertEquals(1, requestsOf("DELETE diaries/2"))
        // 12 月も 11 月も 1 件になる
        compose.onAllNodesWithText("1件").assertCountEquals(2)
        assertEquals(2, requestsOf("diaries?year=2026"))

        tapLabel("戻る")
        see("直近の日記")
        see("押し手が落ちる")
        assertEquals(2, requestsOf("diaries?limit=10"))
    }

    @Test
    fun `年の最後の日記を消すと、新しい年に戻る`() {
        server.responses["DELETE diaries/4"] = ""
        start()
        openList()
        tap("前の年")
        see("2025年")
        edit(0)
        tapLabel("削除")
        server.responses["diaries/years"] = "[2026]"
        tap("削除")
        see("2026年")
        see("風が強く、左に流れた")
        compose.onNodeWithText("前の年").assertIsNotEnabled()
    }

    @Test
    fun `消せなかったら知らせる`() {
        start()
        openList()
        edit(0)
        tapLabel("削除")
        server.failWith = HttpStatusCode.InternalServerError
        tap("削除")
        see("送信できませんでした。しばらくしてからやり直してください")
        see("この日記を削除します。削除した日記は元に戻せません。")
    }

    @Test
    @Config(qualifiers = ENGLISH_DARK)
    fun `英語と暗い色`() {
        start()
        tapTab("Diary")
        see("Recent entries")
        write("Anchor felt solid today")
        screenshot("diary-en-dark")
        tapLabel("See all entries")
        see("2 entries")
        see("1 entry")
        screenshot("diary-list-en-dark")
        compose.onAllNodesWithText("Edit").onFirst().performClick()
        see("Edit entry")
    }
}

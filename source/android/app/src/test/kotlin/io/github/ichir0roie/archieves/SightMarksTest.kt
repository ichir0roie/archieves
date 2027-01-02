package io.github.ichir0roie.archieves

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.ichir0roie.archieves.api.ArchievesApi
import io.github.ichir0roie.archieves.api.SightMarkRead
import io.github.ichir0roie.archieves.state.SessionState
import io.github.ichir0roie.archieves.ui.ArchievesTheme
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.Navigator
import io.github.ichir0roie.archieves.ui.Route
import io.github.ichir0roie.archieves.ui.sight.SightMarkLine
import io.github.ichir0roie.archieves.ui.sight.groupSightMarks
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

private fun mark(
    id: Int,
    bowType: String,
    distanceM: Int,
    value: String,
    recordedOn: String,
    note: String? = null,
) = """{"id":$id,"bow_type":"$bowType","distance_m":$distanceM,"value":"$value",
    "note":${note?.let { "\"$it\"" }},"recorded_on":"$recordedOn"}"""

// API の並び: 弓・距離ごとに、新しい日が先
private val MARKS =
    listOf(
        mark(4, "barebow", 18, "タブの3目盛り下", "2026-12-20"),
        mark(3, "recurve", 30, "2.1", "2026-11-03"),
        mark(2, "recurve", 70, "4.2", "2026-12-27", note = "風が弱い日"),
        mark(1, "recurve", 70, "4.5", "2026-12-01"),
    )

private const val DESCRIPTION = "弓の種類と距離ごとに、サイトの目盛りや、ベアボウの弦を取る位置を残します。書いておくと、ゲーム設定にその距離の値が出ます。"
private const val SAVE_FAILED = "保存できませんでした。しばらくしてからやり直してください"
private const val STORE_NAME = "sight-marks"

/** 照準の目盛り帳と、ゲーム設定に出す照準の行 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = JAPANESE)
class SightMarksTest : AppHarness() {
    private val navLabel: String
        get() = ApplicationProvider.getApplicationContext<Context>().getString(R.string.nav_sight_marks)

    private fun marks(vararg marks: String) {
        server.responses["sight-marks"] = marks.joinToString(",", "[", "]")
    }

    private fun open() {
        start()
        tap("その他")
        tap(navLabel)
        see(DESCRIPTION)
    }

    private fun count(
        text: String,
        expected: Int,
    ) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().size == expected }
    }

    private fun gone(text: String) = count(text, 0)

    private fun assertBody(
        key: String,
        expected: String,
    ) = assertEquals(Json.parseToJsonElement(expected), Json.parseToJsonElement(server.bodyOf(key)))

    /** 窓を開いたままの画面を撮る(土台の screenshot は、窓が重なっていると撮れない) */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun dialogScreenshot(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("build/screenshots/$name.png")
    }

    /** 照準の行だけを、ゲーム設定の画面に置いたつもりで起こす */
    private fun startLine(nav: Navigator) {
        val auth = FakeAuth()
        app =
            AppContainer(
                auth = auth,
                api = ArchievesApi(server.engine, "https://example.com", auth::idToken),
                store = store,
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                clock = { now },
            )
        compose.setContent {
            ArchievesTheme {
                val session by app.session.state.collectAsStateWithLifecycle()
                if (session is SessionState.SignedIn) {
                    CompositionLocalProvider(
                        LocalApp provides app,
                        LocalNav provides nav,
                    ) {
                        SightMarkLine(
                            bowType = "recurve",
                            distanceM = 70,
                            withLink = true,
                        )
                    }
                }
            }
        }
    }

    @Test
    fun `弓と距離ごとに、今の値と前の値を出す`() {
        marks(*MARKS.toTypedArray())
        open()
        see("リカーブ")
        see("ベアボウ")
        see("30m")
        see("70m")
        see("18m")
        // 今の値は、枠の頭と、日付の付いた行の両方に出る
        count("4.2", 2)
        see("4.5")
        see("風が弱い日")
        see("2026/12/27")
        screenshot("sight-marks-ja")
        @Suppress("UNCHECKED_CAST")
        val kept = store.values[USER_ID to STORE_NAME] as List<SightMarkRead>
        assertEquals(listOf(4, 3, 2, 1), kept.map { it.id })
    }

    @Test
    fun `まだ何も書いていない`() {
        marks()
        open()
        see("まだ何も書いていません")
        see("距離を足す")
    }

    @Test
    fun `新しい弓と距離を足す`() {
        marks()
        open()
        see("まだ何も書いていません")
        server.responses["PUT sight-marks"] = mark(5, "barebow", 50, "5.0", "2027-01-02", note = "追い風")
        tap("距離を足す")
        see("照準を書く")
        // 値を入れるまでは保存できない
        compose.onNodeWithText("保存").assertIsNotEnabled()
        tap("ベアボウ")
        compose.onNodeWithText("距離 (m)").performTextReplacement("50")
        compose.onNodeWithText("照準").performTextInput("5.0")
        compose.onNodeWithText("メモ(任意)").performTextInput("  追い風  ")
        see("合わせた日")
        dialogScreenshot("sight-mark-add-ja")
        marks(mark(5, "barebow", 50, "5.0", "2027-01-02", note = "追い風"))
        tap("保存")
        gone("照準を書く")
        assertBody(
            "PUT sight-marks",
            """{"bow_type":"barebow","distance_m":50,"value":"5.0","note":"追い風","recorded_on":"2027-01-02"}""",
        )
        see("50m")
        count("5.0", 2)
        see("追い風")
    }

    @Test
    fun `合わせた日を、前の日にして書く`() {
        marks(*MARKS.toTypedArray())
        open()
        server.responses["PUT sight-marks"] = mark(7, "recurve", 30, "2.3", "2027-01-01")
        compose.onAllNodesWithText("新しい値")[0].performClick()
        see("リカーブ 30m")
        compose.onNodeWithText("照準").performTextReplacement("2.3")
        tap("2027/01/02")
        see("決定")
        dialogScreenshot("sight-mark-date-ja")
        // 先の日は選べない
        compose.onNode(hasText("2027年1月3日", substring = true)).assertIsNotEnabled()
        compose.onNode(hasText("2027年1月1日", substring = true)).performClick()
        tap("決定")
        see("2027/01/01")
        tap("保存")
        gone("照準を書く")
        assertBody(
            "PUT sight-marks",
            """{"bow_type":"recurve","distance_m":30,"value":"2.3","note":null,"recorded_on":"2027-01-01"}""",
        )
    }

    @Test
    fun `距離が範囲の外なら保存できない`() {
        marks()
        open()
        tap("距離を足す")
        compose.onNodeWithText("照準").performTextInput("5.0")
        compose.onNodeWithText("距離 (m)").performTextReplacement("0")
        see("1〜100の整数で入力してください")
        compose.onNodeWithText("保存").assertIsNotEnabled()
        tap("キャンセル")
        gone("照準を書く")
        assertFalse("PUT sight-marks" in server.paths)
    }

    @Test
    fun `今ある弓と距離に、新しい値を書く`() {
        marks(*MARKS.toTypedArray())
        open()
        count("新しい値", 3)
        server.responses["PUT sight-marks"] = mark(6, "recurve", 70, "4.4", "2027-01-02")
        // 並びは、リカーブ 30m・70m、ベアボウ 18m
        compose.onAllNodesWithText("新しい値")[1].performClick()
        see("リカーブ 70m")
        // 前の値から少しだけ直せるよう、今の値を入れてある
        compose.onNodeWithText("照準").performTextReplacement("4.4")
        dialogScreenshot("sight-mark-update-ja")
        tap("保存")
        gone("照準を書く")
        assertBody(
            "PUT sight-marks",
            """{"bow_type":"recurve","distance_m":70,"value":"4.4","note":null,"recorded_on":"2027-01-02"}""",
        )
    }

    @Test
    fun `書いた行を直す`() {
        marks(*MARKS.toTypedArray())
        open()
        server.responses["PUT sight-marks"] = mark(1, "recurve", 70, "4.6", "2026-12-01", note = "スタビライザーを替えた")
        tap("2026/12/01")
        see("照準を直す")
        see("リカーブ 70m")
        compose.onNodeWithText("照準").performTextReplacement("4.6")
        compose.onNodeWithText("メモ(任意)").performTextInput("スタビライザーを替えた")
        tap("保存")
        gone("照準を直す")
        // 弓・距離・日はそのまま送り、その日の行を上書きする
        assertBody(
            "PUT sight-marks",
            """{"bow_type":"recurve","distance_m":70,"value":"4.6","note":"スタビライザーを替えた","recorded_on":"2026-12-01"}""",
        )
    }

    @Test
    fun `書いた行を消す`() {
        marks(*MARKS.toTypedArray())
        open()
        server.responses["DELETE sight-marks/1"] = ""
        tap("2026/12/01")
        see("照準を直す")
        tap("削除")
        see("照準の削除")
        see("2026/12/01 の「4.5」を削除します。元に戻せません。")
        marks(*MARKS.dropLast(1).toTypedArray())
        tap("削除")
        gone("照準の削除")
        gone("2026/12/01")
        assertTrue("DELETE sight-marks/1" in server.paths)
    }

    @Test
    fun `保存できなかったら知らせて、やり直せる`() {
        marks(*MARKS.toTypedArray())
        open()
        server.responses["PUT sight-marks"] = mark(1, "recurve", 70, "4.6", "2026-12-01")
        tap("2026/12/01")
        compose.onNodeWithText("照準").performTextReplacement("4.6")
        server.failWith = HttpStatusCode.InternalServerError
        tap("保存")
        see(SAVE_FAILED)
        see("照準を直す")
        server.failWith = null
        tap("保存")
        gone("照準を直す")
    }

    @Test
    fun `圏外でも、前に読んだ目盛り帳を出す`() {
        store.values[USER_ID to STORE_NAME] = listOf(SightMarkRead(9, "compound", 50, "3.3", null, "2026-10-10"))
        server.offline = true
        open()
        see("コンパウンド")
        see("50m")
        count("3.3", 2)
        see("つながりませんでした。電波の届く所でやり直してください")
        marks(*MARKS.toTypedArray())
        server.offline = false
        tap("もう一度読み込む")
        see("リカーブ")
        gone("コンパウンド")
    }

    @Test
    fun `読めなかったら知らせる`() {
        server.failWith = HttpStatusCode.InternalServerError
        open()
        see("読み込めませんでした。しばらくしてからやり直してください")
    }

    @Test
    fun `照準の行は、控えから前回の値を出し、その場で書き直せる`() {
        store.values[USER_ID to STORE_NAME] = listOf(SightMarkRead(1, "recurve", 70, "4.5", null, "2026-12-01"))
        marks(*MARKS.toTypedArray())
        val nav = Navigator(mutableStateListOf(Route.Home))
        startLine(nav)
        see("前回の照準")
        // 控えの値を出したあと、API から読み直した値になる
        see("4.2")
        see("2026/12/27")
        screenshot("sight-mark-line-ja")
        server.responses["PUT sight-marks"] = mark(6, "recurve", 70, "4.4", "2027-01-02")
        tap("書き直す")
        see("リカーブ 70m")
        compose.onNodeWithText("照準").performTextReplacement("4.4")
        marks(mark(6, "recurve", 70, "4.4", "2027-01-02"), *MARKS.toTypedArray())
        tap("保存")
        gone("照準を書く")
        assertBody(
            "PUT sight-marks",
            """{"bow_type":"recurve","distance_m":70,"value":"4.4","note":null,"recorded_on":"2027-01-02"}""",
        )
        see("4.4")
        tap(navLabel)
        assertEquals(Route.SightMarks, nav.current)
    }

    @Test
    fun `照準の行は、書いたことの無い人には API を読まない`() {
        startLine(Navigator(mutableStateListOf(Route.Home)))
        see("照準を書く")
        compose.onAllNodesWithText("前回の照準").assertCountEquals(0)
        assertFalse("sight-marks" in server.paths)
    }

    @Test
    fun `弓は設定の画面と同じ順、距離は近い順にまとめる`() {
        val marks =
            listOf(
                SightMarkRead(1, "ロングボウ", 30, "a", null, "2026-12-01"),
                SightMarkRead(2, "barebow", 50, "b", null, "2026-12-03"),
                SightMarkRead(3, "barebow", 50, "c", null, "2026-12-02"),
                SightMarkRead(4, "barebow", 18, "d", null, "2026-12-01"),
                SightMarkRead(5, "recurve", 70, "e", null, "2026-12-01"),
            )
        val grouped = groupSightMarks(marks)
        assertEquals(listOf("recurve", "barebow", "ロングボウ"), grouped.map { it.bowType })
        assertEquals(listOf(18, 50), grouped[1].distances.map { it.distanceM })
        assertEquals("b", grouped[1].distances[1].latest.value)
        assertEquals(listOf("c"), grouped[1].distances[1].older.map { it.value })
    }
}

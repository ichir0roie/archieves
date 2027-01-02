package io.github.ichir0roie.archieves

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ichir0roie.archieves.core.score.InputMode
import io.github.ichir0roie.archieves.core.score.RoundSetup
import io.github.ichir0roie.archieves.core.score.ScoreDraft
import io.github.ichir0roie.archieves.core.score.X_SCORE
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.math.min

/** ゲームの設定と、点数の入力 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = JAPANESE)
class EntryTest : AppHarness() {
    private val draft: ScoreDraft? get() = store.drafts[USER_ID]

    private fun key(label: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("key-$label").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("key-$label").performClick()
    }

    private fun field(
        label: String,
        value: String,
    ) {
        compose.onNodeWithText(label).performScrollTo()
        compose.onNodeWithText(label).performTextReplacement(value)
    }

    /** 3 本 × 2 エンド × 1 ラウンドのゲームを、数字で入れる設定で始める */
    private fun startNumberGame() {
        tap("ゲーム開始")
        see("ゲーム設定")
        field("1エンドの矢数", "3")
        field("エンド数", "2")
        field("ラウンド数", "1")
        see("合計 6本 (3本 × 2エンド × 1ラウンド)")
        compose.onNodeWithText("数字だけ").performScrollTo()
        tap("数字だけ")
        tap("ゲーム開始")
        see("ラウンド 1/1")
    }

    @Test
    fun `設定して数字で入れ、終了で送る`() {
        server.responses["PUT games/sheet"] = server.responses.getValue("games/3/sheet")
        start()
        see("ゲーム開始")
        tap("ゲーム開始")
        see("ゲーム設定")
        screenshot("game-setup-ja")
        tapLabel("戻る")
        startNumberGame()

        key("X")
        key("10")
        key("9")
        // 満ちたエンドには入らない
        compose.onNodeWithTag("key-8").assertIsNotEnabled()
        screenshot("entry-numbers-ja")
        assertEquals(listOf(X_SCORE, 10, 9), draft?.points?.map { it.score })

        // 1 本外して入れ直す
        tapLabel("3本目の矢を外す")
        assertEquals(2, draft?.points?.size)
        tapLabel("1矢進む")
        assertEquals(listOf(X_SCORE, 10, 9), draft?.points?.map { it.score })

        tapLabel("1エンド進む")
        key("7")
        key("4")
        key("M")
        see("全ラウンドの記録が終わりました。「終了」でスコアを確認できます。")
        compose.onNodeWithContentDescription("1エンド進む").assertIsNotEnabled()

        tap("エンド 2のコメントを追加")
        compose.onNodeWithText("コメント").performTextReplacement("引き戻した")
        tap("保存")
        see("エンド 2: 引き戻した")

        tapLabel("終了")
        // 送り終えたら、返ってきたスコアを開く。端末の記録は消える
        see("風が強かった")
        assertNull(draft)

        val sent = Json.parseToJsonElement(server.bodyOf("PUT games/sheet")).jsonObject
        assertEquals("client-key-1", sent.getValue("client_key").jsonPrimitive.content)
        assertTrue(sent.getValue("finished").jsonPrimitive.boolean)
        assertEquals("2027-01-02", sent.getValue("recorded_at").jsonPrimitive.content)
        // 新しいゲームなので、id と更新の番号は付けない
        assertEquals(JsonNull, sent.getValue("id"))
        assertEquals(JsonNull, sent.getValue("base_revision"))
        val ends = sent.getValue("rounds").jsonArray.single().jsonObject.getValue("ends").jsonArray.map { it.jsonObject }
        assertEquals(
            listOf(listOf(11, 10, 9), listOf(7, 4, 0)),
            ends.map { end -> end.getValue("points").jsonArray.map { it.jsonObject.getValue("score").jsonPrimitive.int } },
        )
        assertEquals("引き戻した", ends[1].getValue("comment").jsonPrimitive.content)
        // 数字で入れた矢に位置は無い
        assertEquals(JsonNull, ends[0].getValue("points").jsonArray.first().jsonObject.getValue("x"))

        // 一覧は読み直す
        tapLabel("戻る")
        tap("スコア")
        see("2026年")
    }

    @Test
    fun `的の中心を押すと X が入り、満ちたあとに押した矢は外れる`() {
        start()
        tap("ゲーム開始")
        field("1エンドの矢数", "1")
        tap("ゲーム開始")
        see("ラウンド 1/2")

        // 的は枠の下に寄せて置いてある(余白 24dp)
        fun center(
            width: Float,
            height: Float,
            padding: Float,
        ): Offset {
            val diameter = min(width, height) - padding * 2
            return Offset(width / 2, height - padding - diameter / 2)
        }
        compose.onNodeWithTag("target").performTouchInput {
            down(center(width.toFloat(), height.toFloat(), 24.dp.toPx()))
            up()
        }
        val point = draft?.points?.single()
        assertEquals(X_SCORE, point?.score)
        assertEquals(0.5, point?.x ?: 0.0, 0.001)
        assertEquals(0.5, point?.y ?: 0.0, 0.001)
        assertEquals("2027-01-02T01:00:00Z", point?.shotAt)
        screenshot("entry-target-ja")

        // 満ちたエンドでは、押した近くの矢を掴む。動かさずに離せば外す
        compose.onNodeWithTag("target").performTouchInput {
            down(center(width.toFloat(), height.toFloat(), 24.dp.toPx()) + Offset(10.dp.toPx(), 0f))
            up()
        }
        assertEquals(0, draft?.points?.size)
    }

    @Test
    fun `押したまま動かすと、狙う点は指の三分の一だけ動く`() {
        start()
        tap("ゲーム開始")
        tap("ゲーム開始")
        see("ラウンド 1/2")
        var diameter = 0f
        compose.onNodeWithTag("target").performTouchInput {
            diameter = min(width, height) - 24.dp.toPx() * 2
            val center = Offset(width / 2f, height - 24.dp.toPx() - diameter / 2)
            down(center)
            // 的の直径の 0.3 だけ右へ動かすと、狙う点は 0.1 だけ動く(9 点の帯の内側の縁)
            moveBy(Offset(diameter * 0.3f, 0f))
            up()
        }
        val point = draft?.points?.single()
        assertEquals(0.6, point?.x ?: 0.0, 0.001)
        assertEquals(9, point?.score)
    }

    @Test
    fun `開き直すと、途中のゲームを続きから入れられる`() {
        store.drafts[USER_ID] =
            ScoreDraft
                .start("client-key-0", RoundSetup(bowType = "recurve"), InputMode.NUMBER_PAD, today = "2027-01-01")
                .addPoint(9, null, null, now)
        start()
        see("入力の途中のゲームがあります")
        see("2027-01-01・1本")
        screenshot("home-draft-ja")
        tap("続ける")
        see("ラウンド 1/2")
        key("8")
        assertEquals(listOf(9, 8), draft?.points?.map { it.score })
        // 閉じても残る
        tapLabel("閉じる")
        see("入力の途中のゲームがあります")
    }

    @Test
    fun `圏外で終了すると端末に残り、もう一度終了で送れる`() {
        server.responses["PUT games/sheet"] = server.responses.getValue("games/3/sheet")
        start()
        startNumberGame()
        key("X")
        server.offline = true
        tapLabel("終了")
        see("送れませんでした。記録はこの端末に残っています。電波の届く所で、もう一度「終了」を押してください")
        assertEquals(1, draft?.arrowCount)
        server.offline = false
        tapLabel("終了")
        see("風が強かった")
        assertNull(draft)
    }

    @Test
    fun `矢の無いゲームは、終了で送らずに捨てる`() {
        start()
        startNumberGame()
        tapLabel("終了")
        see("ゲーム開始")
        assertNull(draft)
        assertTrue(server.paths.none { it.startsWith("PUT") })
    }

    @Test
    fun `途中のゲームを捨てる`() {
        store.drafts[USER_ID] = ScoreDraft.start("client-key-0", RoundSetup(bowType = "recurve"), InputMode.TARGET, today = "2027-01-01")
        start()
        tap("捨てる")
        see("入力の途中のゲームを捨てますか？ 入れた矢は戻せません")
        // 窓の中の「捨てる」(知らせの中のものより後ろにある)
        compose.onAllNodesWithText("捨てる")[1].performClick()
        see("ゲーム開始")
        assertNull(draft)
    }
}

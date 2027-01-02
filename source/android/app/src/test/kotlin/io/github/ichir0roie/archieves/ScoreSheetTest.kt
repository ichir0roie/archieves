package io.github.ichir0roie.archieves

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ichir0roie.archieves.core.score.InputMode
import io.github.ichir0roie.archieves.core.score.RoundSetup
import io.github.ichir0roie.archieves.core.score.ScoreDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

private const val AI_STATE = """{"status":%s,"can_request":%s,"funding":"free","free_remaining":7,"raises_to_usd":null,"limit_reached":false}"""

private fun aiState(
    status: String?,
    canRequest: Boolean,
) = AI_STATE.format(status?.let { "\"$it\"" } ?: "null", canRequest)

/** 保存したゲームの点数表(コメント・エンドの的・編集・削除・AI コメント) */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = JAPANESE)
class ScoreSheetTest : AppHarness() {
    private fun openSheet() {
        start()
        tap("スコア")
        tap("27日")
        see("風が強かった")
    }

    private fun write(text: String) {
        compose.onNode(hasSetTextAction()).performTextReplacement(text)
        tap("保存")
    }

    private fun scrollTo(text: String) {
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(text))
    }

    @Test
    fun `コメントを書くと、すぐ出して裏で送る`() {
        server.responses["PUT games/3/comment"] = "{}"
        server.responses["DELETE rounds/5/comment"] = ""
        server.responses["PUT rounds/5/comment"] = "{}"
        openSheet()
        tapLabel("ゲームのコメントを追加")
        see("ゲームのコメント")
        write("  後半は風が止んだ  ")
        see("後半は風が止んだ")
        assertEquals("""{"body":"後半は風が止んだ"}""", server.bodyOf("PUT games/3/comment"))

        // 同じ文なら送らない。空にすると消す
        tapLabel("ラウンド 1のコメントを追加")
        write("")
        assertFalse(server.paths.any { it.contains("rounds/5/comment") })
        tapLabel("ラウンド 1のコメントを追加")
        write("肩が上がっていた")
        see("肩が上がっていた")
        tapLabel("ラウンド 1のコメントを追加")
        write("")
        compose.waitUntil(10_000) { "DELETE rounds/5/comment" in server.paths }
        assertTrue(compose.onAllNodesWithText("肩が上がっていた").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `コメントを書けなかったら、文を残してやり直せる`() {
        server.responses["games/3/comments"] =
            """{"game":{"body":"風が強かった","id":1,"user_id":1,"game_id":3},"rounds":[],"ends":[]}"""
        openSheet()
        tapLabel("ゲームのコメントを追加")
        write("書けない文")
        see("ゲームのコメントを保存できませんでした")
        // 画面のコメントは書けている所に戻り、書けなかった文は知らせに残る
        see("風が強かった")
        see("書けない文")
        screenshot("score-sheet-failed-comment-ja")

        server.responses["PUT games/3/comment"] = "{}"
        tap("もう一度保存")
        compose.waitUntil(10_000) { compose.onAllNodesWithText("ゲームのコメントを保存できませんでした").fetchSemanticsNodes().isEmpty() }
        see("書けない文")
        assertEquals(2, server.paths.count { it == "PUT games/3/comment" })
    }

    @Test
    fun `エンドを押すと、そのエンドの矢とコメントを出す`() {
        server.responses["PUT ends/7/comment"] = "{}"
        openSheet()
        tap("引き戻した")
        see("ラウンド 1 エンド 2")
        see("このエンドの矢には位置の記録がありません")
        screenshotWithWindows("score-sheet-end-ja")
        tapLabel("ラウンド 1 エンド 2のコメントを追加")
        write("押し手を伸ばす")
        compose.waitUntil(10_000) { "PUT ends/7/comment" in server.paths }
        assertEquals("""{"body":"押し手を伸ばす"}""", server.bodyOf("PUT ends/7/comment"))
    }

    @Test
    fun `位置のある矢は、的に描く`() {
        server.responses["games/3/sheet"] =
            server.responses.getValue("games/3/sheet").replace(""""score":11,"x":null,"y":null""", """"score":11,"x":0.52,"y":0.47""")
        openSheet()
        compose.onNode(hasScrollAction()).performScrollToNode(androidx.compose.ui.test.hasContentDescription("すべての矢の位置"))
        screenshot("score-sheet-map-ja")
    }

    @Test
    fun `編集で入力の画面に戻り、閉じるとスコアに戻る`() {
        openSheet()
        tapLabel("編集(入力画面に戻る)")
        see("ラウンド 1/1")
        assertEquals(3, store.drafts[USER_ID]?.sheet?.id)
        tapLabel("閉じる")
        see("風が強かった")
    }

    @Test
    fun `保存していない記録があれば、捨ててよいか確かめてから編集する`() {
        store.drafts[USER_ID] =
            ScoreDraft
                .start("client-key-0", RoundSetup(bowType = "recurve"), InputMode.NUMBER_PAD, today = "2027-01-01")
                .addPoint(9, null, null, now)
        openSheet()
        tapLabel("編集(入力画面に戻る)")
        see("保存していない記録があります。捨ててこのゲームを編集しますか?")
        tap("キャンセル")
        assertNull(store.drafts[USER_ID]?.sheet?.id)
        tapLabel("編集(入力画面に戻る)")
        tap("捨てて編集")
        see("ラウンド 1/1")
        assertEquals(3, store.drafts[USER_ID]?.sheet?.id)
    }

    @Test
    fun `ゲームを消すと、一覧に戻る`() {
        server.responses["DELETE games/3"] = ""
        openSheet()
        tapLabel("その他の操作")
        tap("このゲームを削除")
        see("このゲームを削除します。削除したゲームはゴミ箱から戻せます。")
        screenshotWithWindows("score-sheet-delete-ja")
        tap("削除")
        see("2026年")
        assertTrue("DELETE games/3" in server.paths)
    }

    @Test
    fun `ゲームを消せなかったら、知らせて画面に残る`() {
        openSheet()
        tapLabel("その他の操作")
        tap("このゲームを削除")
        tap("削除")
        see("操作できませんでした。見つかりませんでした。消されたか、見られない設定になっています")
        see("風が強かった")
    }

    @Test
    fun `AI にコメントを書き直してもらい、書き終わったら出す`() {
        server.responses["games/3/ai-comment/state"] = aiState(null, canRequest = true)
        server.responses["POST games/3/ai-comment/request"] = aiState("pending", canRequest = false)
        openSheet()
        scrollTo("書き直してもらう")
        see("前半のまとまりが良かった。")
        see("無料で使えます(今月はあと 7 回)")
        screenshot("score-sheet-ai-ja")

        server.responses["games/3/ai-comment/state"] = aiState("running", canRequest = false)
        tap("書き直してもらう")
        see("AI がコメントを書き直しています。1〜3 分ほどで変わります")

        server.responses["games/3/ai-comment/state"] = aiState("done", canRequest = true)
        server.responses["games/3/sheet"] =
            server.responses.getValue("games/3/sheet").replace("前半のまとまりが良かった。", "後半に右へ流れた。")
        ShadowLooper.idleMainLooper(6, TimeUnit.SECONDS)
        scrollTo("後半に右へ流れた。")
        see("後半に右へ流れた。")
    }

    @Test
    fun `AI コメントを消す`() {
        server.responses["DELETE games/3/ai-comment"] = ""
        openSheet()
        tapLabel("その他の操作")
        tap("AIコメントを削除")
        see("AIコメントを削除します。元に戻せません。")
        server.responses["games/3/sheet"] =
            server.responses.getValue("games/3/sheet").replace(Regex(""""ai_comment":\{[^}]*\}"""), """"ai_comment":null""")
        tap("削除")
        compose.waitUntil(10_000) { "DELETE games/3/ai-comment" in server.paths }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("前半のまとまりが良かった。").fetchSemanticsNodes().isEmpty() }
    }
}

package io.github.ichir0roie.archieves

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

private fun feedback(
    id: Int,
    body: String,
    reply: String? = null,
) = """{"id":$id,"user_id":1,"email":"archer@example.com","body":${JsonPrimitive(body)},
    "created_at":"2026-12-2${id}T03:00:00","reply":${reply?.let { JsonPrimitive(it) }},
    "replied_at":${reply?.let { "\"2026-12-2${id}T09:00:00\"" }}}"""

/** お知らせ・使い方・意見箱 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = JAPANESE)
class SupportTest : AppHarness() {
    private fun open(destination: String) {
        start()
        tap("その他")
        tap(destination)
    }

    @Test
    fun `お知らせを見る`() {
        server.responses["announcements"] =
            """[{"id":2,"published_at":"2026-12-30T03:00:00","body":"照準の目盛り帳を足しました。\n距離ごとに残せます"},
                {"id":1,"published_at":"2026-12-01T03:00:00","body":"公開しました"}]"""
        open("お知らせ")
        see("照準の目盛り帳を足しました。\n距離ごとに残せます")
        see("公開しました")
        screenshot("support-announcements-ja")
    }

    @Test
    fun `お知らせが無い`() {
        server.responses["announcements"] = "[]"
        open("お知らせ")
        see("お知らせはありません")
    }

    @Test
    fun `お知らせを読めなかったら知らせて、やり直せる`() {
        server.responses["announcements"] = "[]"
        server.offline = true
        open("お知らせ")
        see("つながりませんでした。電波の届く所でやり直してください")
        server.offline = false
        tap("もう一度読み込む")
        see("お知らせはありません")
    }

    @Test
    fun `使い方を見て、意見箱を開く`() {
        server.responses["feedbacks"] = "[]"
        open("使い方")
        see("記録する")
        see("ホームの「ゲーム開始」で、弓の種類・距離・的の種類・矢の本数を選んで始めます")
        screenshot("support-guide-ja")
        // API は叩かない
        assertFalse(server.paths.any { it.startsWith("announcements") || it.startsWith("feedbacks") })
        compose.onNodeWithText("意見箱を開く").performScrollTo().performClick()
        see("まだ送った内容はありません")
    }

    @Test
    fun `意見を送り、送った意見と返信を見る`() {
        server.responses["feedbacks"] = "[${feedback(2, "的の色を選びたい")},${feedback(1, "統計が見やすい", "ありがとうございます")}]"
        server.responses["POST feedbacks"] = feedback(3, "風の向きを残したい")
        open("意見箱")
        see("的の色を選びたい")
        see("返信待ち")
        see("ありがとうございます")
        compose.onNodeWithText("送信").assertIsNotEnabled()
        screenshot("support-feedback-ja")

        compose.onNodeWithText("内容").performTextInput("  風の向きを残したい\n")
        compose.onNodeWithText("送信").assertIsEnabled()
        server.responses["feedbacks"] = "[${feedback(3, "風の向きを残したい")},${feedback(2, "的の色を選びたい")}]"
        tap("送信")
        see("送信しました")
        // 前後の空白を除いて送る。返信先が空なら、API がアカウントのメールアドレスを使う
        assertEquals("""{"body":"風の向きを残したい","email":null}""", server.bodyOf("POST feedbacks"))
        // 欄を空にして、一覧を読み直す
        see("風の向きを残したい")
        compose.onNodeWithText("送信").assertIsNotEnabled()
    }

    @Test
    fun `返信先を入れて送る`() {
        server.responses["feedbacks"] = "[]"
        server.responses["POST feedbacks"] = feedback(1, "質問です")
        open("意見箱")
        see("まだ送った内容はありません")
        compose.onNodeWithText("内容").performTextInput("質問です")
        compose.onNodeWithText("返信先のメールアドレス").performTextInput(" other@example.com ")
        tap("送信")
        see("送信しました")
        assertEquals("""{"body":"質問です","email":"other@example.com"}""", server.bodyOf("POST feedbacks"))
    }

    @Test
    fun `送れなかったら知らせて、書いた内容を残す`() {
        server.responses["feedbacks"] = "[]"
        open("意見箱")
        see("まだ送った内容はありません")
        compose.onNodeWithText("内容").performTextInput("質問です")
        server.failWith = HttpStatusCode.InternalServerError
        tap("送信")
        see("送れませんでした。しばらくしてからやり直してください")
        see("質問です")
        compose.onAllNodesWithText("送信しました").assertCountEquals(0)
        compose.onNodeWithText("送信").assertIsEnabled()
    }
}

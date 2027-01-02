package io.github.ichir0roie.archieves

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ichir0roie.archieves.auth.SignInFailure
import io.github.ichir0roie.archieves.auth.SignInResult
import io.ktor.http.HttpStatusCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** ログインと、スコアの一覧・点数表 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = JAPANESE)
class AppTest : AppHarness() {
    private fun enterPassword() {
        compose.onNodeWithText("メールアドレス").performTextInput("archer@example.com")
        compose.onNodeWithText("パスワード").performTextInput("correct horse battery")
        compose.onNodeWithText("サインイン").performClick()
    }

    private fun openLog() {
        tap("スコア")
        see("2026年")
    }

    @Test
    fun `二段階認証のコードを入れて、一覧とスコアを見る`() {
        start(
            FakeAuth(
                signedIn = false,
                onSignIn = { email, password ->
                    assertEquals("archer@example.com" to "correct horse battery", email to password)
                    SignInResult.CodeRequired
                },
                onCode = { if (it == "123456") SignInResult.Done else SignInResult.Failed(SignInFailure.BAD_CODE) },
            ),
        )
        see("サインイン")
        compose.onNodeWithText("サインイン").assertIsNotEnabled()
        screenshot("sign-in-ja")
        enterPassword()

        see("認証アプリのコード")
        compose.onNodeWithText("認証アプリのコード").performTextInput("000000")
        compose.onNodeWithText("サインイン").performClick()
        see("コードが違います")
        compose.onNodeWithText("000000").performTextReplacement("123456")
        compose.onNodeWithText("サインイン").performClick()

        see("ゲーム開始")
        screenshot("home-ja")
        openLog()
        see("12月")
        see("2件")
        see("27日")
        screenshot("score-log-ja")
        tap("27日")
        see("ラウンド 1")
        see("50m・122cm(標準)")
        see("風が強かった")
        // 合計は X を 10 点に数える: 29 + 11。ゲームの合計点と、最後のエンドまでの合計に出る
        compose.onAllNodesWithText("40").assertCountEquals(2)
        see("屋外")
        screenshot("score-sheet-ja")
        tapLabel("戻る")
        see("2026年")
    }

    @Test
    fun `年を替える`() {
        start()
        openLog()
        compose.onNodeWithText("次の年").assertIsNotEnabled()
        tap("前の年")
        see("2024年")
        see("5月")
        compose.onNodeWithText("前の年").assertIsNotEnabled()
        // 点の付いていないゲーム
        see("3日")
        assertTrue("games?year=2024&limit=10000" in server.paths)
    }

    @Test
    fun `パスワードが違う`() {
        start(FakeAuth(signedIn = false, onSignIn = { _, _ -> SignInResult.Failed(SignInFailure.BAD_CREDENTIALS) }))
        see("サインイン")
        enterPassword()
        see("メールアドレスかパスワードが違います")
        assertEquals(emptyList<String>(), server.paths)
    }

    @Test
    fun `圏外なら知らせて、やり直せる`() {
        server.offline = true
        start()
        tap("スコア")
        see("つながりませんでした。電波の届く所でやり直してください")
        server.offline = false
        tap("もう一度読み込む")
        see("2026年")
    }

    @Test
    fun `サーバーの失敗`() {
        start()
        see("ゲーム開始")
        server.failWith = HttpStatusCode.InternalServerError
        tap("スコア")
        see("読み込めませんでした。しばらくしてからやり直してください")
    }

    @Test
    fun `途中でログインが切れたら、サインインに戻す`() {
        start()
        openLog()
        server.failWith = HttpStatusCode.Unauthorized
        tap("27日")
        see("サインインの期限が切れました。もう一度サインインしてください")
    }

    @Test
    fun `まだゲームが無い`() {
        server.responses["games/years"] = "[]"
        start()
        tap("スコア")
        see("まだゲームがありません")
    }

    @Test
    fun サインアウトする() {
        val auth = FakeAuth()
        start(auth)
        tap("その他")
        tap("サインアウト")
        see("メールアドレス")
        compose.waitUntil { !auth.signedIn }
    }

    @Test
    @Config(qualifiers = ENGLISH_DARK)
    fun `英語・暗い配色`() {
        start()
        tap("Scores")
        see("2026")
        see("Dec")
        see("2 games")
        screenshot("score-log-en-dark")
        tap("27")
        see("Round 1")
        screenshot("score-sheet-en-dark")
    }
}

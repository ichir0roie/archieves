package io.github.ichir0roie.archieves

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.ichir0roie.archieves.api.ArchievesApi
import io.github.ichir0roie.archieves.auth.Auth
import io.github.ichir0roie.archieves.auth.SignInFailure
import io.github.ichir0roie.archieves.auth.SignInRequiredException
import io.github.ichir0roie.archieves.auth.SignInResult
import io.github.ichir0roie.archieves.ui.App
import io.github.ichir0roie.archieves.ui.AppActions
import io.github.ichir0roie.archieves.ui.AppViewModel
import io.github.ichir0roie.archieves.ui.ArchievesTheme
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException

private const val JAPANESE = "ja-w412dp-h915dp-notnight-420dpi"
private const val ENGLISH_DARK = "en-w412dp-h915dp-night-420dpi"

/** 画面から API の手前までを、偽のログインと偽の API の応答で通す */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = JAPANESE)
class AppTest {
    @get:Rule
    val compose = createComposeRule()

    private class FakeAuth(
        var signedIn: Boolean,
        private val onSignIn: (String, String) -> SignInResult = { _, _ -> SignInResult.Done },
        private val onCode: (String) -> SignInResult = { SignInResult.Done },
    ) : Auth {
        override suspend fun isSignedIn() = signedIn

        override suspend fun signIn(
            email: String,
            password: String,
        ) = onSignIn(email, password).also { signedIn = it == SignInResult.Done }

        override suspend fun confirmCode(code: String) = onCode(code).also { signedIn = it == SignInResult.Done }

        override suspend fun signOut() {
            signedIn = false
        }

        override suspend fun idToken() = if (signedIn) "token" else throw SignInRequiredException()
    }

    private val requests = mutableListOf<String>()

    /** 次の要求から返す失敗。null なら決めた応答を返す */
    private var failWith: HttpStatusCode? = null
    private var offline = false
    private var responses = RESPONSES

    private val engine =
        MockEngine { request ->
            assertEquals("Bearer token", request.headers[HttpHeaders.Authorization])
            val path = request.url.encodedPathAndQuery.removePrefix("/api/v1/")
            requests += path
            if (offline) throw IOException("圏外")
            respond(
                content = if (failWith == null) responses.getValue(path) else """{"detail":"失敗"}""",
                status = failWith ?: HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }

    private fun start(auth: Auth) {
        val viewModel = AppViewModel(auth, ArchievesApi(engine, "https://example.com", auth::idToken))
        val actions =
            AppActions(
                signIn = { email, password -> viewModel.signIn(email, password) },
                confirmCode = { viewModel.confirmCode(it) },
                signOut = viewModel::signOut,
                loadLog = viewModel::loadLog,
                openGame = viewModel::openGame,
                closeGame = viewModel::closeGame,
            )
        compose.setContent {
            val state by viewModel.state.collectAsState()
            ArchievesTheme { App(state, actions) }
        }
    }

    private fun see(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(text).assertIsDisplayed()
    }

    private fun screenshot(name: String) = compose.onRoot().captureRoboImage("build/screenshots/$name.png")

    private fun enterPassword() {
        compose.onNodeWithText("メールアドレス").performTextInput("archer@example.com")
        compose.onNodeWithText("パスワード").performTextInput("correct horse battery")
        compose.onNodeWithText("サインイン").performClick()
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

        see("2026年")
        see("12月")
        see("2件")
        see("27日")
        screenshot("score-log-ja")
        compose.onNodeWithText("27日").performClick()
        see("ラウンド 1")
        see("50m・122cm")
        see("風が強かった")
        // 合計は X を 10 点に数える: 29 + 11。ゲームの合計点と、最後のエンドまでの合計に出る
        compose.onAllNodesWithText("40").assertCountEquals(2)
        see("X 1   10 1   M 1")
        screenshot("score-sheet-ja")
        compose.onNodeWithText("戻る").performClick()
        see("2026年")
    }

    @Test
    fun `年を替える`() {
        start(FakeAuth(signedIn = true))
        see("2026年")
        compose.onNodeWithText("次の年").assertIsNotEnabled()
        compose.onNodeWithText("前の年").performClick()
        see("2024年")
        see("5月")
        compose.onNodeWithText("前の年").assertIsNotEnabled()
        // 点の付いていないゲーム
        see("3日")
        assertTrue("games?year=2024&limit=10000" in requests)
    }

    @Test
    fun `パスワードが違う`() {
        start(FakeAuth(signedIn = false, onSignIn = { _, _ -> SignInResult.Failed(SignInFailure.BAD_CREDENTIALS) }))
        see("サインイン")
        enterPassword()
        see("メールアドレスかパスワードが違います")
        assertEquals(emptyList<String>(), requests)
    }

    @Test
    fun `圏外なら知らせて、やり直せる`() {
        offline = true
        start(FakeAuth(signedIn = true))
        see("つながりませんでした。電波の届く所でやり直してください")
        offline = false
        compose.onNodeWithText("もう一度読み込む").performClick()
        see("2026年")
    }

    @Test
    fun `登録していない人には、Web での登録を案内する`() {
        failWith = HttpStatusCode.NotFound
        start(FakeAuth(signedIn = true))
        see("プロフィールがまだありません。ブラウザの Archieves で登録してください")
    }

    @Test
    fun `サーバーの失敗`() {
        failWith = HttpStatusCode.InternalServerError
        start(FakeAuth(signedIn = true))
        see("読み込めませんでした。しばらくしてからやり直してください")
    }

    @Test
    fun `途中でログインが切れたら、サインインに戻す`() {
        start(FakeAuth(signedIn = true))
        see("2026年")
        failWith = HttpStatusCode.Unauthorized
        compose.onNodeWithText("27日").performClick()
        see("サインインの期限が切れました。もう一度サインインしてください")
    }

    @Test
    fun `まだゲームが無い`() {
        responses = mapOf("games/years" to "[]")
        start(FakeAuth(signedIn = true))
        see("まだゲームがありません")
    }

    @Test
    fun サインアウトする() {
        val auth = FakeAuth(signedIn = true)
        start(auth)
        see("2026年")
        compose.onNodeWithText("サインアウト").performClick()
        see("メールアドレス")
        compose.waitUntil { !auth.signedIn }
    }

    @Test
    @Config(qualifiers = ENGLISH_DARK)
    fun `英語・暗い配色`() {
        start(FakeAuth(signedIn = true))
        see("2026")
        see("Dec")
        see("2 games")
        screenshot("score-log-en-dark")
        compose.onNodeWithText("27").performClick()
        see("Round 1")
        screenshot("score-sheet-en-dark")
    }
}

private fun point(
    number: Int,
    score: Int,
) = """{"number":$number,"score":$score,"x":null,"y":null,"recorded_at":"2026-12-27T10:00:00","shot_at":null,
    "id":$number,"end_id":1,"user_id":1,"x_cm":null,"y_cm":null}"""

private fun game(
    id: Int,
    date: String,
) = """{"recorded_at":"$date","game_size":1,"bow_type":"recurve","arrow_diameter_mm":5,"all_in":false,
    "backfilled":false,"nock_color":null,"fletch_color":"red","place":null,"venue":null,"weather":null,
    "wind_speed":null,"wind_direction":null,"user_id":1,"id":$id,"match_id":null,"deleted_at":null}"""

private val RESPONSES =
    mapOf(
        "games/years" to "[2026,2024]",
        "games?year=2026&limit=10000" to
            "[${game(1, "2026-11-03")},${game(2, "2026-12-20")},${game(3, "2026-12-27")}]",
        "games/scores?year=2026" to
            """[{"game_id":1,"total_score":280,"end_average":46.7,"point_average":7.8},
                {"game_id":2,"total_score":301,"end_average":50.2,"point_average":8.4},
                {"game_id":3,"total_score":40,"end_average":20.0,"point_average":6.7}]""",
        "games?year=2024&limit=10000" to "[${game(4, "2024-05-03")}]",
        "games/scores?year=2024" to
            """[{"game_id":4,"total_score":0,"end_average":null,"point_average":null}]""",
        // added_later は、アプリより後に API へ足された欄
        "games/3/sheet" to
            """{"id":3,"client_key":null,"user_id":1,"recorded_at":"2026-12-27","game_size":1,"bow_type":"recurve",
                "arrow_diameter_mm":5,"all_in":false,"backfilled":false,"nock_color":null,"fletch_color":null,
                "place":null,"venue":"outdoor","weather":null,"wind_speed":null,"wind_direction":null,"match_id":null,
                "comment":"風が強かった","added_later":{"a":1},
                "ai_comment":{"game_id":3,"body":"前半のまとまりが良かった。","author":"AI","updated_at":"2026-12-27T12:00:00"},
                "revision":"0123456789abcdef",
                "rounds":[{"id":5,"number":1,"recorded_at":"2026-12-27T10:00:00","end_size":3,"round_size":2,
                    "distance_m":50,"target_type":"122cm","comment":null,"ends":[
                        {"id":6,"number":1,"recorded_at":"2026-12-27T10:00:00","comment":null,"has_photo":false,
                         "points":[${point(1, 11)},${point(2, 10)},${point(3, 9)}]},
                        {"id":7,"number":2,"recorded_at":"2026-12-27T10:05:00","comment":"引き戻した","has_photo":false,
                         "points":[${point(4, 7)},${point(5, 4)},${point(6, 0)}]}]}]}""",
    )

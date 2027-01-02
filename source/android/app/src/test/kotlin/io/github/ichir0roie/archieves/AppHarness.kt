package io.github.ichir0roie.archieves

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.ichir0roie.archieves.api.ArchievesApi
import io.github.ichir0roie.archieves.auth.Account
import io.github.ichir0roie.archieves.auth.Accounts
import io.github.ichir0roie.archieves.auth.Auth
import io.github.ichir0roie.archieves.auth.SignInRequiredException
import io.github.ichir0roie.archieves.auth.SignInResult
import io.github.ichir0roie.archieves.auth.TwoFactor
import io.github.ichir0roie.archieves.core.score.ScoreDraft
import io.github.ichir0roie.archieves.core.score.ShotTime
import io.github.ichir0roie.archieves.data.LocalStore
import io.github.ichir0roie.archieves.data.StoreKey
import io.github.ichir0roie.archieves.photo.PhotoEnvironment
import io.github.ichir0roie.archieves.ui.App
import io.github.ichir0roie.archieves.ui.ArchievesTheme
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Rule
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

const val JAPANESE = "ja-w412dp-h915dp-notnight-420dpi"
const val ENGLISH_DARK = "en-w412dp-h915dp-night-420dpi"

const val USER_ID = "user-1"

class FakeAuth(
    var signedIn: Boolean = true,
    private val onSignIn: (String, String) -> SignInResult = { _, _ -> SignInResult.Done },
    private val onCode: (String) -> SignInResult = { SignInResult.Done },
    override val accounts: Accounts? = null,
) : Auth {
    override suspend fun isSignedIn() = signedIn

    override suspend fun account() = if (signedIn) Account(USER_ID, "archer@example.com") else null

    override suspend fun signIn(
        email: String,
        password: String,
    ) = onSignIn(email, password).also { signedIn = it == SignInResult.Done }

    override suspend fun confirmCode(code: String) = onCode(code).also { signedIn = it == SignInResult.Done }

    override suspend fun signOut() {
        signedIn = false
    }

    override suspend fun idToken() = if (signedIn) "token" else throw SignInRequiredException()

    override val twoFactor: TwoFactor? = null

    override suspend fun deleteUser(): Boolean {
        signedIn = false
        return true
    }
}

/** 端末の保存の代わり。テストの間だけ覚える */
class MemoryStore : LocalStore {
    val drafts = mutableMapOf<String, ScoreDraft>()
    val values = mutableMapOf<Pair<String, String>, Any?>()

    override suspend fun loadDraft(userId: String) = drafts[userId]

    override suspend fun saveDraft(
        userId: String,
        draft: ScoreDraft,
    ) {
        drafts[userId] = draft
    }

    override suspend fun deleteDraft(userId: String) {
        drafts.remove(userId)
    }

    @Suppress("UNCHECKED_CAST")
    override suspend fun <T> load(
        userId: String,
        key: StoreKey<T>,
    ): T = if (userId to key.name in values) values[userId to key.name] as T else key.default()

    override suspend fun <T> save(
        userId: String,
        key: StoreKey<T>,
        value: T,
    ) {
        values[userId to key.name] = value
    }

    override suspend fun clear(userId: String) {
        drafts.remove(userId)
        values.keys.removeAll { it.first == userId }
    }
}

/**
 * 偽の API。応答は「メソッド パス」で引く(GET はパスだけでよい)。
 * 決めていない口は 404 を返す(画面は「見つかりませんでした」を出す)
 */
class FakeServer {
    data class Request(
        val method: String,
        val path: String,
        val body: String,
    )

    // API の呼び出しは並んで届くので、足すのと読むのが重なっても壊れないものにする
    val requests: MutableList<Request> = CopyOnWriteArrayList()
    val responses = mutableMapOf<String, String>()

    /** 画像などの、文字でない応答。GET のパス(置き場へ直に送る URL なら、その URL)で引く */
    val files: MutableMap<String, ByteArray> = ConcurrentHashMap()

    /** PUT で送られた本文そのまま。「PUT パス」で引く(写真を置き場へ送る口) */
    val uploads: MutableMap<String, ByteArray> = ConcurrentHashMap()

    /** 圏外として扱う口(「メソッド パス」)。ほかの口は通す */
    val unreachable: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** 次の要求から返す失敗。null なら決めた応答を返す */
    var failWith: HttpStatusCode? = null
    var offline = false

    val paths: List<String> get() = requests.map { if (it.method == "GET") it.path else "${it.method} ${it.path}" }

    fun bodyOf(key: String): String = requests.last { "${it.method} ${it.path}" == key }.body

    val engine =
        MockEngine { request ->
            // API でない所(写真の置き場の署名付き URL)には、ログインを付けずに直に送る
            val storage = request.url.host != "example.com"
            assertEquals(if (storage) null else "Bearer token", request.headers[HttpHeaders.Authorization])
            val path = if (storage) request.url.toString() else request.url.encodedPathAndQuery.removePrefix("/api/v1/")
            val method = request.method.value
            val sent = request.body.toByteArray()
            requests += Request(method, path, sent.decodeToString())
            if (request.method == HttpMethod.Put) uploads["$method $path"] = sent
            if (offline || "$method $path" in unreachable) throw IOException("圏外")
            val file = files[path].takeIf { request.method == HttpMethod.Get && failWith == null }
            if (file != null) {
                return@MockEngine respond(
                    content = file,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "image/jpeg"),
                )
            }
            val content = responses["$method $path"] ?: responses[path].takeIf { request.method == HttpMethod.Get }
            val status = failWith ?: if (content == null) HttpStatusCode.NotFound else HttpStatusCode.OK
            respond(
                content = if (status == HttpStatusCode.OK) content.orEmpty() else """{"detail":"失敗"}""",
                status = status,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
}

/** 画面から API の手前までを、偽のログインと偽の API の応答で通すテストの土台 */
abstract class AppHarness {
    @get:Rule
    val compose = createComposeRule()

    val server = FakeServer().apply { responses += RESPONSES }
    val store = MemoryStore()
    lateinit var app: AppContainer

    /** 写真モードが端末に求めるもの(写真の置き場・カメラ)。start の前に入れれば、写真モードを撮れる */
    var photoEnvironment: PhotoEnvironment? = null

    /** 端末の時計の代わり */
    var now = ShotTime("2027-01-02", "2027-01-02T01:00:00Z")

    fun start(auth: Auth = FakeAuth()) {
        app =
            AppContainer(
                auth = auth,
                api = ArchievesApi(server.engine, "https://example.com", auth::idToken),
                store = store,
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                clock = { now },
                newClientKey = { "client-key-1" },
                photoEnvironment = photoEnvironment,
            )
        compose.setContent {
            ArchievesTheme { App(app) }
        }
    }

    fun see(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(text).assertIsDisplayed()
    }

    fun tap(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(text).performClick()
    }

    /** 文字でなく、読み上げの名前で押す(形だけのボタン) */
    fun tapLabel(label: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription(label).performClick()
    }

    fun screenshot(name: String) = compose.onRoot().captureRoboImage("build/screenshots/$name.png")

    /** 窓(ダイアログ・下から出るシート)を開いたままの画面を撮る。screenshot は窓が重なると撮れない */
    @OptIn(ExperimentalRoborazziApi::class)
    fun screenshotWithWindows(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("build/screenshots/$name.png")
    }
}

fun point(
    number: Int,
    score: Int,
) = """{"number":$number,"score":$score,"x":null,"y":null,"recorded_at":"2026-12-27T10:00:00","shot_at":null,
    "id":$number,"end_id":1,"user_id":1,"x_cm":null,"y_cm":null}"""

fun game(
    id: Int,
    date: String,
) = """{"recorded_at":"$date","game_size":1,"bow_type":"recurve","arrow_diameter_mm":5,"all_in":false,
    "backfilled":false,"nock_color":null,"fletch_color":"red","place":null,"venue":null,"weather":null,
    "wind_speed":null,"wind_direction":null,"user_id":1,"id":$id,"match_id":null,"deleted_at":null}"""

// added_later は、アプリより後に API へ足された欄
const val SHEET_3 =
    """{"id":3,"client_key":null,"user_id":1,"recorded_at":"2026-12-27","game_size":1,"bow_type":"recurve",
    "arrow_diameter_mm":5,"all_in":false,"backfilled":false,"nock_color":null,"fletch_color":null,
    "place":null,"venue":"outdoor","weather":null,"wind_speed":null,"wind_direction":null,"match_id":null,
    "comment":"風が強かった","added_later":{"a":1},
    "ai_comment":{"game_id":3,"body":"前半のまとまりが良かった。","author":"AI","updated_at":"2026-12-27T12:00:00"},
    "revision":"0123456789abcdef",
    "rounds":[{"id":5,"number":1,"recorded_at":"2026-12-27T10:00:00","end_size":3,"round_size":2,
        "distance_m":50,"target_type":"122cm","comment":null,"ends":[
            {"id":6,"number":1,"recorded_at":"2026-12-27T10:00:00","comment":null,"has_photo":false,
             "points":[%1,%2,%3]},
            {"id":7,"number":2,"recorded_at":"2026-12-27T10:05:00","comment":"引き戻した","has_photo":false,
             "points":[%4,%5,%6]}]}]}"""

val RESPONSES =
    mapOf(
        "users/me" to
            """{"name":"的場 射子","nickname":null,"region_id":null,"id":1,"sub":"$USER_ID","organization_id":null,
                "is_admin":false,"profile_visibility":"private","ranking_visibility":"private",
                "score_visibility":"private","diary_visibility":"private"}""",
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
        "games/3/sheet" to
            SHEET_3
                .replace("%1", point(1, 11))
                .replace("%2", point(2, 10))
                .replace("%3", point(3, 9))
                .replace("%4", point(4, 7))
                .replace("%5", point(5, 4))
                .replace("%6", point(6, 0)),
    )

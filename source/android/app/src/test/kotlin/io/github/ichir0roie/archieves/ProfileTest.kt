package io.github.ichir0roie.archieves

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.ichir0roie.archieves.api.ArchievesApi
import io.github.ichir0roie.archieves.api.CURRENT_USER_NOT_REGISTERED
import io.github.ichir0roie.archieves.state.SessionState
import io.github.ichir0roie.archieves.ui.App
import io.github.ichir0roie.archieves.ui.ArchievesTheme
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.Navigator
import io.github.ichir0roie.archieves.ui.Route
import io.github.ichir0roie.archieves.ui.profile.ORGANIZATION_SEARCH_DELAY_MS
import io.github.ichir0roie.archieves.ui.profile.ProfileScreen
import io.github.ichir0roie.archieves.ui.profile.RankingFilter
import io.github.ichir0roie.archieves.ui.profile.RankingPeriod
import io.github.ichir0roie.archieves.ui.profile.RankingScreen
import io.github.ichir0roie.archieves.ui.profile.formatRankingValue
import io.github.ichir0roie.archieves.ui.profile.query
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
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
import org.robolectric.shadows.ShadowLooper
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.TimeUnit

private fun me(
    name: String = "的場 射子",
    nickname: String? = null,
    profileVisibility: String = "private",
    rankingVisibility: String = "private",
) = """{"name":"$name","nickname":${nickname?.let { "\"$it\"" }},"region_id":null,"id":1,"sub":"$USER_ID",
    "organization_id":null,"is_admin":false,"profile_visibility":"$profileVisibility",
    "ranking_visibility":"$rankingVisibility","score_visibility":"private","diary_visibility":"private"}"""

private fun ranked(
    rank: Int,
    id: Int,
    name: String,
    value: Double,
    rounds: Int,
    visible: Boolean = true,
) = """{"rank":$rank,"user":{"id":$id,"name":"$name","profile_visible":$visible},"value":$value,
    "round_count":$rounds,"arrow_count":${rounds * 36}}"""

private val RANKING =
    listOf(
        ranked(1, 2, "弓野 引", 660.0, 2),
        ranked(2, 1, "的場 射子", 640.0, 4),
        ranked(3, 3, "矢口 番", 600.0, 6, visible = false),
    ).joinToString(",", "[", "]")

private const val MONTH = "public/ranking?metric=total_score&start=2027-01-01&end=2027-01-31"

private fun statistics(
    count: Int,
    average: Double?,
) = """{"count":$count,"total":1250,"min":${average?.let { 300 }},"max":${average?.let { 330 }},
    "average":$average,"median":${average?.let { 310.0 }}}"""

private fun profile(
    id: Int,
    name: String,
    nickname: String?,
    organization: String?,
    gameIds: String?,
    diaries: String?,
) = """{"user":{"id":$id,"name":"$name","nickname":${nickname?.let { "\"$it\"" }},"organization":$organization},
    "game_count":2,"period_start":"2026-12-20","period_end":"2026-12-27",
    "rounds":${statistics(4, 312.5)},"ends":${statistics(24, 52.0)},"points":${statistics(144, 8.7)},
    "recent_game_ids":$gameIds,"recent_diaries":$diaries}"""

private const val CLUB = """{"id":7,"name":"Kyudo Club"}"""

private val OTHER_PROFILE =
    profile(
        id = 2,
        name = "弓野 引",
        nickname = "ゆみの",
        organization = CLUB,
        gameIds = "[2,3]",
        diaries = """[{"id":9,"user_id":2,"body":"押し手を意識した","created_at":"2026-12-27T09:30:00"}]""",
    )

private val MY_PROFILE =
    profile(
        id = 1,
        name = "的場 射子",
        nickname = null,
        organization = null,
        gameIds = "[]",
        diaries = "[]",
    )

private fun placed(
    number: Int,
    score: Int,
    x: Double,
    y: Double,
) = point(number, score).replace(""""x":null,"y":null""", """"x":$x,"y":$y""")

private val SHARED_SCORES =
    """[{"id":3,"owner_name":"弓野 引","recorded_at":"2026-12-27","bow_type":"recurve","comment":"風が強かった",
    "rounds":[{"id":5,"number":1,"recorded_at":"2026-12-27T10:00:00","end_size":3,"round_size":1,
        "distance_m":50,"target_type":"122cm","comment":"後半に崩れた","ends":[
            {"id":6,"number":1,"recorded_at":"2026-12-27T10:00:00","comment":"引き戻した","has_photo":false,
             "points":[${placed(1, 11, 0.5, 0.49)},${placed(2, 9, 0.56, 0.45)},${point(3, 0)}]}]}]}]"""

private fun myOrganization(
    organization: String? = CLUB,
    requested: String? = null,
    manager: Boolean = true,
    pending: Int = 2,
) = """{"organization":$organization,"is_manager":$manager,"requested_organization":$requested,
    "pending_requests":$pending}"""

private const val ORGANIZATION =
    """{"name":"Kyudo Club","formal_name":"弓道倶楽部","description":"週末に射っています",
    "homepage_url":"https://example.com/club","location":"東京都","parent_organization_id":8,"id":7,
    "parent_organization":{"id":8,"name":"Tokyo Archery"}}"""

private fun members(
    requests: List<Int>,
    yuminoIsManager: Boolean = false,
    withYumino: Boolean = true,
) = """{"requests":[${
    requests.joinToString(",") {
        """{"id":$it,"user_id":${it + 10},"user_name":"申請 $it","user_nickname":null,
            "created_at":"2026-12-30T03:00:00"}"""
    }
}],"members":[{"user_id":1,"user_name":"的場 射子","user_nickname":null,"is_manager":true}${
    if (withYumino) {
        """,{"user_id":2,"user_name":"弓野 引","user_nickname":"ゆみの","is_manager":$yuminoIsManager}"""
    } else {
        ""
    }
}]}"""

private fun organizationBilling(plan: String) =
    """{"accepts_subscription":true,"price":{"free_uses":10,"max_comments_per_day":5,"tiers":[{"max_uses":30,"monthly_usd":1},
        {"max_uses":100,"monthly_usd":3},{"max_uses":null,"monthly_usd":5}]},"plan":$plan,"invoices":[]}"""

private const val SAVE_FAILED = "保存できませんでした。しばらくしてからやり直してください"

/** ランキング・プロフィール・プロフィールの設定と登録・組織 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = JAPANESE)
class ProfileTest : AppHarness() {
    /** 口ごとの失敗(ステータスと理由)。土台の偽の API は、失敗させる口と理由を選べない */
    private val failures =
        mutableMapOf(
            // 組織が払う AI のサブスクは、管理する人にだけ読める。試すテストが応答を入れる
            "organizations/7/ai-subscription" to (HttpStatusCode.Forbidden to "Not a manager"),
            "organizations/8/ai-subscription" to (HttpStatusCode.Forbidden to "Not a manager"),
        )

    /** 土台の偽の API と同じ応答を返し、failures にある口だけを失敗させる */
    private val engine =
        MockEngine { request ->
            val path = request.url.encodedPathAndQuery.removePrefix("/api/v1/")
            val method = request.method.value
            server.requests += FakeServer.Request(method, path, request.body.toByteArray().decodeToString())
            if (server.offline) throw IOException("圏外")
            val content = server.responses["$method $path"] ?: server.responses[path].takeIf { method == "GET" }
            val (status, detail) =
                failures[if (method == "GET") path else "$method $path"]
                    ?: server.failWith?.let { it to "失敗" }
                    ?: if (content == null) HttpStatusCode.NotFound to "失敗" else HttpStatusCode.OK to ""
            respond(
                content = if (status == HttpStatusCode.OK) content.orEmpty() else """{"detail":"$detail"}""",
                status = status,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }

    private fun container(): AppContainer {
        val auth = FakeAuth()
        return AppContainer(
            auth = auth,
            api = ArchievesApi(engine, "https://example.com", auth::idToken),
            store = store,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            clock = { now },
        )
    }

    private fun startApp() {
        app = container()
        compose.setContent {
            ArchievesTheme { App(app) }
        }
    }

    /** 一つの画面だけを、ログインしたあとの枠の外で起こす */
    private fun startScreen(
        nav: Navigator,
        screen: @Composable () -> Unit,
    ) {
        app = container()
        compose.setContent {
            ArchievesTheme {
                val session by app.session.state.collectAsStateWithLifecycle()
                if (session is SessionState.SignedIn) {
                    CompositionLocalProvider(
                        LocalApp provides app,
                        LocalNav provides nav,
                        content = screen,
                    )
                }
            }
        }
    }

    private fun openRanking() {
        server.responses[MONTH] = RANKING
        startApp()
        tap("その他")
        tap("ランキング")
        see("弓野 引")
    }

    private fun openMyProfile() {
        server.responses["public/users/1/profile"] = MY_PROFILE
        startApp()
        tap("その他")
        tap("プロフィール")
        see("まだ日記がありません")
    }

    private fun openSettings(mine: String = myOrganization()) {
        server.responses["users/me/organization"] = mine
        openMyProfile()
        tapLabel("プロフィール設定へ")
        see("プロフィールの公開範囲")
    }

    private fun openOrganization(members: String) {
        server.responses["organizations/7"] = ORGANIZATION
        server.responses["organizations/7/members"] = members
        openSettings()
        tap("メンバーの管理(申請 2 件)")
        see("弓道倶楽部")
    }

    private fun scrollTo(text: String) {
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(text))
    }

    private fun tapSave(label: String = "保存") {
        compose.onNodeWithText(label).performScrollTo().performClick()
    }

    private fun count(
        text: String,
        expected: Int,
    ) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().size == expected }
    }

    /** 画面に出ないもの(送った要求・セッション)を待つ。待つ間も、画面の側の処理を進める */
    private fun until(condition: () -> Boolean) =
        compose.waitUntil(10_000) {
            compose.waitForIdle()
            condition()
        }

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

    /** 組織の名前を打って、打ち終わりを待った候補が出るまで進める */
    private fun typeOrganization(text: String) {
        compose.onNodeWithText("組織の名前").performTextReplacement(text)
        compose.waitForIdle()
        ShadowLooper.idleMainLooper(ORGANIZATION_SEARCH_DELAY_MS, TimeUnit.MILLISECONDS)
    }

    private val sessionMe get() = (app.session.state.value as SessionState.SignedIn).me

    @Test
    fun `ランキングを、期間・基準・弓・距離・所属で絞る`() {
        openRanking()
        see("660点")
        see("2 ラウンド")
        see("矢口 番")
        see("ランキングを公開している人(全体公開か、同じ所属へのグループ公開)だけが載ります。")
        screenshot("ranking-ja")

        val year = "start=2027-01-01&end=2027-12-31"
        server.responses["public/ranking?metric=total_score&$year"] = "[${ranked(1, 1, "的場 射子", 7200.4, 24)}]"
        tap("年間")
        see("7200点")
        see("24 ラウンド")

        server.responses["public/ranking?metric=average_point_score&$year"] = "[${ranked(1, 1, "的場 射子", 8.4, 24)}]"
        tap("矢平均")
        see("8.40点/本")

        server.responses["public/ranking?metric=average_point_score&$year&bow_type=compound"] =
            "[${ranked(1, 1, "的場 射子", 9.1, 12)}]"
        tap("弓の種類")
        tap("コンパウンド")
        see("9.10点/本")
        see("弓の種類: コンパウンド")

        server.responses["public/ranking?metric=average_point_score&$year&bow_type=compound&distance_m=70"] =
            "[${ranked(1, 1, "的場 射子", 9.2, 6)}]"
        tap("距離")
        tap("70m")
        see("9.20点/本")

        server.responses["organizations/search?q=Kyu"] = "[$CLUB]"
        server.responses["public/ranking?metric=average_point_score&$year&bow_type=compound&distance_m=70&organization_id=7"] =
            "[]"
        tap("所属")
        typeOrganization("Kyu")
        dialogScreenshot("ranking-organization-ja")
        tap("Kyudo Club")
        see("該当するデータがありません")
        see("所属: Kyudo Club")

        // 全期間は、期間を送らない
        server.responses["public/ranking?metric=average_point_score&bow_type=compound&distance_m=70&organization_id=7"] =
            "[${ranked(1, 1, "的場 射子", 9.3, 3)}]"
        tap("全期間")
        see("9.30点/本")
    }

    @Test
    fun `期間と値の出し方`() {
        val today = LocalDate.parse("2028-02-10")
        assertEquals(
            "2028-02-01" to "2028-02-29",
            RankingFilter(period = RankingPeriod.MONTH).query(today).let { it.start to it.end },
        )
        assertEquals(
            "2028-01-01" to "2028-12-31",
            RankingFilter(period = RankingPeriod.YEAR).query(today).let { it.start to it.end },
        )
        assertEquals(null to null, RankingFilter(period = RankingPeriod.TOTAL).query(today).let { it.start to it.end })
        assertEquals("641", formatRankingValue("total_score", 640.6))
        assertEquals("312.5", formatRankingValue("average_round_score", 312.5))
        assertEquals("8.40", formatRankingValue("average_point_score", 8.4))
    }

    @Test
    fun `試合から来たランキングは、その試合で絞り、外せる`() {
        server.responses["public/ranking?metric=total_score&match_id=AB12"] = RANKING
        server.responses["public/ranking?metric=total_score"] = "[]"
        startScreen(Navigator(mutableStateListOf(Route.Ranking(matchId = "AB12")))) { RankingScreen(matchId = "AB12") }
        see("弓野 引")
        see("試合で絞ったときは、公開範囲に依らず試合に出た人を全員載せます。")
        tap("試合 AB12 のみ")
        see("該当するデータがありません")
        see("ランキングを公開している人(全体公開か、同じ所属へのグループ公開)だけが載ります。")
    }

    @Test
    fun `ランキングを読めなかったら知らせて、やり直せる`() {
        server.responses[MONTH] = RANKING
        startApp()
        tap("その他")
        server.failWith = HttpStatusCode.InternalServerError
        tap("ランキング")
        see("読み込めませんでした。しばらくしてからやり直してください")
        server.failWith = null
        tap("もう一度読み込む")
        see("弓野 引")
    }

    @Test
    fun `ランキングから人のプロフィールと、公開しているスコアを見る`() {
        server.responses["public/users/2/profile"] = OTHER_PROFILE
        server.responses["public/scores?game_ids=2&game_ids=3"] = SHARED_SCORES
        openRanking()
        // プロフィールを見せない人の行は押せない
        tap("矢口 番")
        tap("弓野 引")
        see("(ゆみの)")
        see("Kyudo Club")
        see("直近2ゲームの統計 (2026/12/20 〜 2026/12/27)")
        see("ラウンド合計点")
        see("312.5")
        screenshot("profile-ja")
        assertFalse("public/users/3/profile" in server.paths)
        // 他人のプロフィールに、設定への入口は出さない
        count("プロフィール設定へ", 0)

        scrollTo("押し手を意識した")
        see("直近の日記")
        tap("直近2ゲームのスコアを見る")
        see("公開スコア")
        see("1ゲーム")
        see("2026/12/27")
        see("風が強かった")
        see("後半に崩れた")
        see("引き戻した")
        screenshot("profile-shared-scores-ja")
        tapLabel("戻る")
        see("直近2ゲームのスコアを見る")
    }

    @Test
    fun `公開されていないプロフィール`() {
        failures["public/users/2/profile"] = HttpStatusCode.Forbidden to "Profile is not visible"
        openRanking()
        tap("弓野 引")
        see("このプロフィールは公開されていません")
        count("もう一度読み込む", 0)
    }

    @Test
    fun `消えた人のプロフィールは、見つからないと知らせる`() {
        openRanking()
        tap("弓野 引")
        see("見つかりませんでした。消されたか、見られない設定になっています")
    }

    @Test
    fun `自分のプロフィール`() {
        openMyProfile()
        see("的場 射子")
        see("直近のスコア")
        see("まだゲームがありません")
        tapLabel("プロフィール設定へ")
        see("プロフィール設定")
    }

    @Test
    fun `プロフィールの設定を変えて保存する`() {
        openSettings()
        see("Kyudo Club")
        see("メンバーの管理(申請 2 件)")
        screenshot("profile-settings-ja")

        compose.onNodeWithText("名前").performTextReplacement("")
        compose.onNodeWithText("保存").assertIsNotEnabled()
        compose.onNodeWithText("名前").performTextReplacement("的場 新")
        compose.onNodeWithText("ニックネーム").performTextInput(" まとば ")
        compose.onAllNodesWithText("全体公開")[0].performClick()
        compose.onAllNodesWithText("グループ公開")[1].performClick()
        server.responses["organizations/search?q=New"] = """[{"id":9,"name":"New Archers"}]"""
        tap("変える")
        typeOrganization("New")
        see("New Archers")
        // 候補に無い名前も、そのまま決められる
        typeOrganization("New Club")
        tap("決定")
        see("New Club")

        server.responses["PUT users/me/organization"] =
            myOrganization(requested = """{"id":10,"name":"New Club"}""")
        server.responses["PATCH users/me"] =
            me(name = "的場 新", nickname = "まとば", profileVisibility = "public", rankingVisibility = "organization")
        tapSave()
        // 保存すると、前の画面(プロフィール)へ戻って読み直す
        see("まだ日記がありません")
        assertBody("PUT users/me/organization", """{"name":"New Club"}""")
        assertBody(
            "PATCH users/me",
            """{"name":"的場 新","nickname":"まとば","profile_visibility":"public","ranking_visibility":"organization",
                "score_visibility":"private","diary_visibility":"private"}""",
        )
        assertEquals("的場 新", sessionMe?.name)
        until { server.paths.count { it == "public/users/1/profile" } == 2 }
    }

    @Test
    fun `所属を空にして保存するときは、確かめてから抜ける`() {
        openSettings(myOrganization(manager = false))
        count("メンバーの管理(申請 2 件)", 0)
        tap("変える")
        tap("所属なしにする")
        see("所属なし")
        server.responses["PUT users/me/organization"] = myOrganization(organization = null, manager = false, pending = 0)
        server.responses["PATCH users/me"] = me()
        tapSave()
        see("「Kyudo Club」から抜けます。戻るには、もう一度申請して承認を受けます。")
        assertFalse("PUT users/me/organization" in server.paths)
        tap("抜ける")
        see("まだ日記がありません")
        assertBody("PUT users/me/organization", """{"name":null}""")
    }

    @Test
    fun `申請中の所属を出し、所属を変えなければ所属は送らない`() {
        openSettings(myOrganization(requested = """{"id":10,"name":"New Club"}""", manager = false))
        see("「New Club」に申請中です。承認されるまで、所属は「Kyudo Club」のままです。")
        server.failWith = HttpStatusCode.InternalServerError
        tapSave()
        see(SAVE_FAILED)

        server.failWith = null
        server.responses["PATCH users/me"] = me()
        tapSave()
        see("まだ日記がありません")
        assertFalse("PUT users/me/organization" in server.paths)
        assertBody(
            "PATCH users/me",
            """{"name":"的場 射子","nickname":null,"profile_visibility":"private","ranking_visibility":"private",
                "score_visibility":"private","diary_visibility":"private"}""",
        )
    }

    @Test
    fun `設定を読めなかったら知らせて、やり直せる`() {
        openMyProfile()
        server.offline = true
        tapLabel("プロフィール設定へ")
        see("つながりませんでした。電波の届く所でやり直してください")
        server.offline = false
        server.responses["users/me/organization"] = myOrganization(organization = null, manager = false, pending = 0)
        tap("もう一度読み込む")
        see("所属なし")
    }

    @Test
    fun `初めての人を登録する`() {
        failures["users/me"] = HttpStatusCode.NotFound to CURRENT_USER_NOT_REGISTERED
        server.responses["POST users/me/ensure"] = me(name = "新人 射手")
        server.responses["PATCH users/me"] = me(name = "新人 射手", profileVisibility = "public")
        startApp()
        see("はじめに、プロフィールを登録してください。名前と公開範囲は、あとから変えられます。")
        // 名前には、仮にメールアドレスを入れておく
        see("archer@example.com")
        see("サインアウト")
        screenshot("profile-register-ja")
        compose.onNodeWithText("名前").performTextReplacement("新人 射手")
        compose.onAllNodesWithText("全体公開")[0].performClick()
        tapSave("登録")
        until { sessionMe?.name == "新人 射手" }
        assertFalse((app.session.state.value as SessionState.SignedIn).unregistered)
        assertBody("POST users/me/ensure", """{"name":"新人 射手","nickname":null,"region_id":null}""")
        assertBody(
            "PATCH users/me",
            """{"name":"新人 射手","nickname":null,"profile_visibility":"public","ranking_visibility":"private",
                "score_visibility":"private","diary_visibility":"private"}""",
        )
        assertFalse("PUT users/me/organization" in server.paths)
        // 登録が済んだら、ログインしたあとの画面に入る
        see("ホーム")
    }

    @Test
    fun `登録の前にプロフィールを開くと、登録へ送る`() {
        failures["users/me"] = HttpStatusCode.NotFound to CURRENT_USER_NOT_REGISTERED
        val nav = Navigator(mutableStateListOf(Route.Home, Route.Profile()))
        startScreen(nav) { ProfileScreen(userId = null) }
        until { nav.current == Route.ProfileSettings }
        assertEquals(listOf(Route.Home, Route.ProfileSettings), nav.stack.toList())
    }

    @Test
    fun `組織を管理する人は、組織が払う AI のサブスクを申し込んで、解約する`() {
        failures.remove("organizations/7/ai-subscription")
        server.responses["organizations/7/ai-subscription"] = organizationBilling(plan = "null")
        openOrganization(members(requests = emptyList()))
        scrollTo("AI のサブスク(組織で払う)")
        see("所属している人が、無料の分を使い切ったあとも使えます。月額は、その月に使った人それぞれの回数で決まり、一人 \$1 から、最大でも \$5 です。")

        val plan = """{"month":"2027-01","max_usd":3,"total_usd":4,"user_count":2,"uses":45,"is_ending":false}"""
        server.responses["PUT organizations/7/ai-subscription"] = organizationBilling(plan)
        scrollTo("月額 \$1 から申し込む")
        tap("月額 \$1 から申し込む")
        see("一人あたりの月額の上限を選んでください。使った回数で決まる月額が、これより高くなることはありません。")
        see("だれが何回使ったかは表示しません。")
        tap("月 100 回まで")
        dialogScreenshot("organization-ai-plan-dialog-ja")
        tap("申し込む")
        // 窓が閉じるまで待つ(窓の中にもスクロールする所があり、開いている間は scrollTo の相手が決まらない)
        count("申し込む", 0)
        scrollTo("今月使った人")
        see("2 人")
        see("45 回")
        see("一人の月額の上限")
        assertBody("PUT organizations/7/ai-subscription", """{"max_usd":3}""")
        screenshot("organization-ai-plan-ja")

        server.responses["DELETE organizations/7/ai-subscription"] = organizationBilling(plan.replace("false", "true"))
        scrollTo("サブスクを解約する")
        tap("サブスクを解約する")
        see("2027年1月の終わりで解約します。それまでは使えて、2027年1月の分は請求されます。")
        // 窓の題も同じ文なので、押せるものに絞る
        compose.onNode(hasText("サブスクを解約する") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        count("サブスクを解約する", 0)
        scrollTo("解約をやめて続ける")
        see("解約しました。2027年1月の終わりまで使えます。")
    }

    @Test
    fun `組織の申請を承認・断り、メンバーを管理する人にして、外す`() {
        openOrganization(members(requests = listOf(11, 12)))
        see("週末に射っています")
        see("東京都")
        see("https://example.com/club")
        see("Tokyo Archery")
        see("申請 11")
        screenshot("organization-ja")

        server.responses["POST organizations/7/requests/11/approve"] = members(requests = listOf(12))
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("申請 11"))
        compose.onAllNodesWithText("承認する")[0].performClick()
        count("申請 11", 0)

        server.responses["DELETE organizations/7/requests/12"] = members(requests = emptyList())
        tap("断る")
        see("承認を待っている申請はありません")

        server.responses["PATCH organizations/7/members/2"] = members(requests = emptyList(), yuminoIsManager = true)
        scrollTo("弓野 引 (ゆみの)")
        see("メンバー(2 人)")
        tapLabel("弓野 引の操作")
        tap("管理する人にする")
        count("管理する人", 2)
        assertBody("PATCH organizations/7/members/2", """{"is_manager":true}""")

        server.responses["DELETE organizations/7/members/2"] = members(requests = emptyList(), withYumino = false)
        tapLabel("弓野 引の操作")
        see("管理から外す")
        tap("外す")
        see("「弓野 引」を組織から外します。戻るには、もう一度申請して承認を受けます。")
        dialogScreenshot("organization-remove-ja")
        tap("外す")
        see("メンバー(1 人)")
        assertTrue("DELETE organizations/7/members/2" in server.paths)
    }

    @Test
    fun `組織の操作に失敗したら知らせる`() {
        openOrganization(members(requests = listOf(11)))
        scrollTo("申請 11")
        server.failWith = HttpStatusCode.InternalServerError
        tap("承認する")
        scrollTo("操作できませんでした。しばらくしてからやり直してください")
        see("操作できませんでした。しばらくしてからやり直してください")
        see("申請 11")
    }

    @Test
    fun `管理していない人には、組織の情報だけを出す`() {
        failures["organizations/7/members"] = HttpStatusCode.Forbidden to "Not a manager"
        server.responses["public/users/2/profile"] = OTHER_PROFILE
        server.responses["organizations/7"] = ORGANIZATION
        server.responses["organizations/8"] = ORGANIZATION.replace("Kyudo Club", "Tokyo Archery")
        openRanking()
        tap("弓野 引")
        tap("Kyudo Club")
        see("弓道倶楽部")
        count("参加の申請", 0)
        count("もう一度読み込む", 0)
        // 上位の組織へ移れる
        tap("Tokyo Archery")
        until { "organizations/8" in server.paths }
    }

    @Test
    @Config(qualifiers = ENGLISH_DARK)
    fun `英語・暗い色でも読める`() {
        server.responses["users/me/organization"] = myOrganization(requested = """{"id":10,"name":"New Club"}""")
        server.responses["public/users/1/profile"] = MY_PROFILE
        server.responses[MONTH] = RANKING
        startApp()
        tap("More")
        tap("Ranking")
        see("660 pts")
        screenshot("ranking-en-dark")
        tapLabel("Back")
        tap("Profile")
        tapLabel("Profile settings")
        see("Who can see you in the ranking")
        see("Waiting for approval to join \"New Club\". Until then, you stay in \"Kyudo Club\".")
        screenshot("profile-settings-en-dark")
    }
}

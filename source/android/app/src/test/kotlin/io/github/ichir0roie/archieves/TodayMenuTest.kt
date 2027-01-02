package io.github.ichir0roie.archieves

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ichir0roie.archieves.api.ArchievesApi
import io.github.ichir0roie.archieves.api.TodayMenuRead
import io.github.ichir0roie.archieves.api.TodayMenuStateRead
import io.github.ichir0roie.archieves.api.requestTodayMenu
import io.github.ichir0roie.archieves.core.score.ShotTime
import io.github.ichir0roie.archieves.ui.ArchievesTheme
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.Navigator
import io.github.ichir0roie.archieves.ui.Route
import io.github.ichir0roie.archieves.ui.menu.HomeTodayMenu
import io.github.ichir0roie.archieves.ui.menu.MENU_POLL_INTERVAL_MS
import io.github.ichir0roie.archieves.ui.menu.MenuBlock
import io.github.ichir0roie.archieves.ui.menu.MenuSectionKind
import io.github.ichir0roie.archieves.ui.menu.menuSummary
import io.github.ichir0roie.archieves.ui.menu.parseTodayMenu
import io.github.ichir0roie.archieves.ui.menu.splitFlowStep
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

private const val TODAY = "2027-01-02"

private const val BODY =
    "【今日の目標】\n・70m の 6 本の平均を 50 点にそろえる\n" +
        "【気をつけること】\n・押し手の肩を上げない\n・風の強い日は早めに射つ\n" +
        "【練習の流れ】\n・30m で 18 本。フォームを確かめる\n・70m で 36 本"

private fun menu(
    date: String,
    body: String = BODY,
) = """{"menu_date":"$date","body":${JsonPrimitive(body)},"author":"AI","updated_at":"${date}T00:30:00"}"""

private fun menuState(
    menu: String? = null,
    status: String? = null,
    canRequest: Boolean = false,
    needsConsent: Boolean = false,
    funding: String? = null,
    freeRemaining: Int = 0,
    raisesToUsd: Int? = null,
    limitReached: Boolean = false,
) = """{"menu_date":"$TODAY","menu":$menu,"status":${status?.let { JsonPrimitive(it) }},"can_request":$canRequest,
    "needs_consent":$needsConsent,"funding":${funding?.let { JsonPrimitive(it) }},"free_remaining":$freeRemaining,
    "raises_to_usd":$raisesToUsd,"limit_reached":$limitReached}"""

private const val PAST = "today-menus?before=$TODAY&limit=30"

/** 今日のメニュー(画面と、ホームに置く部品) */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = JAPANESE)
class TodayMenuTest : AppHarness() {
    private val written = menuState(menu = menu(TODAY), status = "done")
    private val writable =
        menuState(
            canRequest = true,
            funding = "free",
            freeRemaining = 7,
        )
    private val running = menuState(status = "running")

    /** written を読んだときに、端末に置くもの */
    private val cachedState =
        TodayMenuStateRead(
            menuDate = TODAY,
            menu = TodayMenuRead(TODAY, BODY, "AI", "${TODAY}T00:30:00"),
            status = "done",
            canRequest = false,
            needsConsent = false,
            freeRemaining = 0,
            limitReached = false,
        )

    init {
        server.responses[PAST] = "[]"
    }

    private fun open() {
        start()
        tap("その他")
        tap("今日のメニュー")
    }

    /** 一覧を、その文字が出る所まで送る(読み込みが済むまで待つ) */
    private fun scrollTo(text: String) {
        compose.waitUntil(10_000) {
            try {
                compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))
                true
            } catch (_: AssertionError) {
                false
            }
        }
    }

    /** 画面に出ないことを待つ。API の応答の続きは画面のスレッドで動くので、待つたびに画面を落ち着かせる */
    private fun waitUntilIdle(condition: () -> Boolean) {
        compose.waitUntil(10_000) {
            compose.waitForIdle()
            condition()
        }
    }

    /** AI が書いている間の、次の読み直しまで時計を進める */
    private fun waitForPoll() {
        compose.mainClock.advanceTimeBy(MENU_POLL_INTERVAL_MS)
    }

    private val nav = Navigator(mutableStateListOf<Route>(Route.Home))

    /** ホームに置く部品だけを出す */
    private fun startHome() {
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
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalNav provides nav,
                ) { HomeTodayMenu() }
            }
        }
    }

    @Test
    fun `今日のメニューと、前の日までのメニューを見る`() {
        server.responses["today-menu"] = written
        server.responses[PAST] =
            "[${menu("2027-01-01", "【今日の目標】\n・30m で 300 点\n【練習の流れ】\n・30m で 36 本")},${menu("2026-12-30", "軽く流す")}]"
        open()
        see("1月2日(土)")
        see("今日の目標")
        see("70m の 6 本の平均を 50 点にそろえる")
        see("押し手の肩を上げない")
        // 練習の流れは、最初の文と補足に分けて、射つ順の番号を付ける
        see("30m で 18 本")
        see("フォームを確かめる")
        see("70m で 36 本")
        see("2")
        screenshot("menu-today-ja")

        scrollTo("軽く流す")
        see("前の日までのメニュー")
        see("1月1日(金)")
        see("12月30日(水)")
        // 畳んでいる間は目標の一行だけ。開くと本文を出す
        see("30m で 300 点")
        compose.onAllNodesWithText("30m で 36 本").assertCountEquals(0)
        tap("1月1日(金)")
        scrollTo("30m で 36 本")
        see("30m で 36 本")
        screenshot("menu-past-ja")
        // 開いただけでは頼まない
        assertFalse("POST today-menu/request" in server.paths)
    }

    @Test
    @Config(qualifiers = ENGLISH_DARK)
    fun `英語と暗い色で見る`() {
        server.responses["today-menu"] = written
        server.responses[PAST] = "[${menu("2027-01-01", "軽く流す")}]"
        start()
        tap("More")
        tap("Today's menu")
        see("Sat, January 2")
        see("Earlier menus")
        see("Fri, January 1")
        screenshot("menu-today-en-dark")
    }

    @Test
    fun `AI に書いてもらい、書き終わるまで読み直す`() {
        server.responses["today-menu"] = writable
        server.responses["POST today-menu/request"] = running
        open()
        see("今日のメニューはまだありません。")
        see("無料で使えます(今月はあと 7 回)")
        screenshot("menu-empty-ja")
        server.responses["today-menu"] = running
        tap("AI に書いてもらう")
        see("AI が今日のメニューを書いています。1〜3 分ほどで出ます。この画面を離れても続きます")
        assertTrue("POST today-menu/request" in server.paths)

        server.responses["today-menu"] = written
        waitForPoll()
        see("70m の 6 本の平均を 50 点にそろえる")
    }

    @Test
    fun `もう書いてあって頼めないとき(409)は、今の状態を読み直す`() {
        val headers = headersOf(HttpHeaders.ContentType, "application/json")
        val engine =
            MockEngine { request ->
                if (request.method == HttpMethod.Post) {
                    respond("""{"detail":"Today's menu cannot be requested now"}""", HttpStatusCode.Conflict, headers)
                } else {
                    respond(written, HttpStatusCode.OK, headers)
                }
            }
        val api = ArchievesApi(engine, "https://example.com") { "token" }
        assertEquals(BODY, runBlocking { api.requestTodayMenu() }.menu?.body)
    }

    @Test
    fun `同意してから頼む`() {
        server.responses["today-menu"] =
            menuState(
                needsConsent = true,
                funding = "free",
                freeRemaining = 10,
            )
        server.responses["PUT users/me/ai"] =
            """{"consented":true,"complimentary":false,"free_limit":10,"free_remaining":10,"organization_subscribes":false,
                "billing":{"accepts_subscription":false,"price":{"free_uses":10,"max_comments_per_day":5,"tiers":[]},
                "plan":null,"invoices":[]}}"""
        open()
        see("AI に書いてもらうには、記録と日記を Anthropic に送ることへの同意が要ります。")
        compose.onAllNodesWithText("AI に書いてもらう").assertCountEquals(0)
        tap("送る内容を確かめる")
        see("AI の利用")
        see("プライバシーポリシー")
        screenshot("menu-consent-ja")
        server.responses["today-menu"] = writable
        tap("同意して使う")
        see("AI に書いてもらう")
        assertEquals("""{"consented":true}""", server.bodyOf("PUT users/me/ai"))
        // 同意しただけでは頼まない
        assertFalse("POST today-menu/request" in server.paths)
    }

    @Test
    fun `使い切った人には、設定と自分の AI を案内する`() {
        server.responses["today-menu"] = menuState(limitReached = true)
        open()
        see("今月 AI を使える分を使い切りました。来月の 1 日にまた使えるようになります。")
        see("設定で確かめる")
        compose.onAllNodesWithText("設定を開く").assertCountEquals(0)
        tap("自分の AI に書いてもらう")
        see("設定を開く")
    }

    @Test
    fun `月額が上がる人には、頼む前に額を見せる`() {
        server.responses["today-menu"] =
            menuState(
                canRequest = true,
                funding = "subscription",
                raisesToUsd = 2,
            )
        open()
        see("次の 1 回から、今月の月額が $2 になります")
    }

    @Test
    fun `AI が書けなかった`() {
        server.responses["today-menu"] =
            menuState(
                status = "failed",
                canRequest = true,
                funding = "organization",
            )
        open()
        see("AI が今日のメニューを書けませんでした")
        see("所属の組織のサブスクから使います")
        compose.onAllNodesWithText("今日のメニューはまだありません。").assertCountEquals(0)
    }

    @Test
    fun `頼めなかったら知らせる`() {
        server.responses["today-menu"] = writable
        open()
        see("AI に書いてもらう")
        server.failWith = HttpStatusCode.InternalServerError
        tap("AI に書いてもらう")
        see("AI に頼めませんでした。しばらくしてからやり直してください")
    }

    @Test
    fun `前の日までのメニューの続きを読む`() {
        server.responses["today-menu"] = written
        // 12/31 から 12/2 までの 30 件
        server.responses[PAST] = (31 downTo 2).joinToString(",", "[", "]") { menu("2026-12-%02d".format(it), "12/$it の目標") }
        server.responses["today-menus?before=2026-12-02&limit=30"] = "[${menu("2026-12-01", "12/1 の目標")}]"
        open()
        scrollTo("もっと読む")
        tap("もっと読む")
        scrollTo("12/1 の目標")
        assertTrue("today-menus?before=2026-12-02&limit=30" in server.paths)
        // 30 件に満たなければ、続きは無い
        compose.onAllNodesWithText("もっと読む").assertCountEquals(0)
        see("12月2日(水)")
    }

    @Test
    fun `読めなかったら知らせて、やり直せる`() {
        server.responses["today-menu"] = written
        server.offline = true
        open()
        see("つながりませんでした。電波の届く所でやり直してください")
        server.offline = false
        tap("もう一度読み込む")
        see("1月2日(土)")
    }

    @Test
    fun `ホームのボタンを押すと、その場で書かせる`() {
        server.responses["today-menu"] = writable
        server.responses["POST today-menu/request"] = running
        startHome()
        see("今日のメニュー")
        see("押すと、直近の記録と日記から AI が書きます")
        screenshot("menu-home-start-ja")
        // 押すと、今の状態を読み直してから頼む
        tap("今日のメニュー")
        waitUntilIdle { "POST today-menu/request" in server.paths }
        server.responses["today-menu"] = running
        see("今日のメニュー 1月2日(土)")
        see("AI が今日のメニューを書いています。1〜3 分ほどで出ます。この画面を離れても続きます")

        server.responses["today-menu"] = written
        waitForPoll()
        see("70m の 6 本の平均を 50 点にそろえる")
        screenshot("menu-home-ja")
        tap("前の日までのメニューを見る")
        assertEquals(Route.TodayMenu, nav.current)
    }

    @Test
    fun `ホームでは、すぐに頼めないときは押したあとに案内を出す`() {
        server.responses["today-menu"] = menuState(needsConsent = true)
        startHome()
        see("押すと、直近の記録と日記から AI が書きます")
        tap("今日のメニュー")
        see("送る内容を確かめる")
        assertFalse("POST today-menu/request" in server.paths)
    }

    @Test
    fun `ホームは、圏外でもこの端末で見た今日の分を出し、失敗は知らせない`() {
        store.values[USER_ID to "today-menu"] = cachedState
        server.offline = true
        startHome()
        see("70m の 6 本の平均を 50 点にそろえる")
        compose.onAllNodesWithText("つながりませんでした。電波の届く所でやり直してください").assertCountEquals(0)
    }

    @Test
    fun `前の日に見た分は出さない`() {
        store.values[USER_ID to "today-menu"] = cachedState
        // 日本時間では、もう次の日
        now = ShotTime("2027-01-02", "2027-01-02T15:30:00Z")
        server.offline = true
        startHome()
        see("押すと、直近の記録と日記から AI が書きます")
        compose.onAllNodesWithText("70m の 6 本の平均を 50 点にそろえる").assertCountEquals(0)
    }

    @Test
    fun `読んだ今日の分を端末に置く`() {
        server.responses["today-menu"] = written
        startHome()
        see("70m の 6 本の平均を 50 点にそろえる")
        waitUntilIdle { store.values[USER_ID to "today-menu"] != null }
        assertEquals(cachedState, store.values[USER_ID to "today-menu"])
    }

    @Test
    fun `画面は、圏外ならこの端末で見た今日の分と、失敗の知らせを出す`() {
        store.values[USER_ID to "today-menu"] = cachedState
        server.offline = true
        open()
        see("70m の 6 本の平均を 50 点にそろえる")
        see("つながりませんでした。電波の届く所でやり直してください")
    }

    @Test
    fun `本文を見出しごとに分ける`() {
        val sections = parseTodayMenu("はじめの文\n続き\n\n$BODY\n番号の無い行")
        assertEquals(listOf(null, "今日の目標", "気をつけること", "練習の流れ"), sections.map { it.heading })
        assertEquals(
            listOf(MenuSectionKind.OTHER, MenuSectionKind.GOAL, MenuSectionKind.OTHER, MenuSectionKind.FLOW),
            sections.map { it.kind },
        )
        assertEquals(listOf(MenuBlock.Paragraph("はじめの文\n続き")), sections[0].blocks)
        assertEquals(listOf(MenuBlock.Bullets(listOf("押し手の肩を上げない", "風の強い日は早めに射つ"))), sections[2].blocks)
        // 読み取れない行は、捨てずに文として残す
        assertEquals(MenuBlock.Paragraph("番号の無い行"), sections[3].blocks.last())

        assertEquals("70m の 6 本の平均を 50 点にそろえる", menuSummary(BODY))
        assertEquals("軽く流す", menuSummary("軽く流す\n\n【気をつけること】\n・力まない"))
        assertEquals("30m で 18 本" to "フォームを確かめる", splitFlowStep("30m で 18 本。フォームを確かめる"))
        assertEquals("70m で 36 本" to "", splitFlowStep("70m で 36 本"))
    }
}

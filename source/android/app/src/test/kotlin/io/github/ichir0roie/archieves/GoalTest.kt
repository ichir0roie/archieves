package io.github.ichir0roie.archieves

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ichir0roie.archieves.api.ArchievesApi
import io.github.ichir0roie.archieves.api.PracticeGoalRead
import io.github.ichir0roie.archieves.state.SessionState
import io.github.ichir0roie.archieves.ui.ArchievesTheme
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.Navigator
import io.github.ichir0roie.archieves.ui.Route
import io.github.ichir0roie.archieves.ui.goal.PracticeGoalCard
import io.github.ichir0roie.archieves.ui.goal.axisMax
import io.github.ichir0roie.archieves.ui.goal.daysLeft
import io.github.ichir0roie.archieves.ui.goal.monthlyArrows
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

// 直近 12 週。古い週が先で、最後が今週(2026-12-28 の月曜から)
private val WEEK_STARTS =
    listOf(
        "2026-10-12",
        "2026-10-19",
        "2026-10-26",
        "2026-11-02",
        "2026-11-09",
        "2026-11-16",
        "2026-11-23",
        "2026-11-30",
        "2026-12-07",
        "2026-12-14",
        "2026-12-21",
        "2026-12-28",
    )
private val WEEK_ARROWS = listOf(0, 120, 310, 330, 300, 90, 360, 320, 150, 300, 420)

/**
 * API の応答。テストの時計は 2027-01-02(土)。
 *
 * @param weekly 今の目標。null なら決めていない(前の週の目標は残る)
 * @param arrows 今週の本数
 */
private fun goal(
    weekly: Int?,
    arrows: Int = 180,
    streak: Int = 2,
    weekEnd: String = "2027-01-03",
): String {
    val weeks =
        WEEK_STARTS.mapIndexed { index, start ->
            val count = WEEK_ARROWS.getOrElse(index) { arrows }
            // 目標は 3 週目から。今週の分は、今の目標
            val weekGoal = if (index < 2) null else if (index == WEEK_STARTS.lastIndex) weekly else 300
            """{"start":"$start","arrows":$count,"goal":$weekGoal,"achieved":${weekGoal != null && count >= weekGoal}}"""
        }
    return """{"weekly_arrows":$weekly,
        "week":{"start":"2026-12-28","end":"$weekEnd","arrows":$arrows,"goal":$weekly},
        "month":{"start":"2027-01-01","end":"2027-01-31","arrows":72,"goal":${weekly?.let { monthlyArrows(it, "2027-01-02") }}},
        "streak_weeks":$streak,"best_streak_weeks":4,"achieved_weeks":6,
        "recent_weeks":[${weeks.joinToString(",")}]}"""
}

private const val DESCRIPTION = "週に射つ本数を決めると、今週と今月の本数がホームに出ます。数えるのは、ゲームに記録した矢です。"
private const val STORE_NAME = "practice-goal"

/** 練習の目標の画面と、ホームに出す今週の目標 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = JAPANESE)
class GoalTest : AppHarness() {
    private val json = Json { ignoreUnknownKeys = true }

    private fun string(id: Int): String = ApplicationProvider.getApplicationContext<Context>().getString(id)

    private fun open(description: String = DESCRIPTION) {
        start()
        tap(string(R.string.nav_more))
        tap(string(R.string.nav_goal))
        see(description)
    }

    private fun scrollSee(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()
    }

    private fun gone(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }
    }

    /** 偽の API に、その口の要求が届くまで待つ */
    private fun requested(path: String) {
        // 要求の並びは API の側のスレッドが足すので、読んでいる間に変わったら次の回で読み直す
        compose.waitUntil(10_000) { runCatching { path in server.paths }.getOrDefault(false) }
        compose.waitForIdle()
    }

    private fun assertBody(expected: String) =
        assertEquals(Json.parseToJsonElement(expected), Json.parseToJsonElement(server.bodyOf("PUT practice-goal")))

    private fun keep(response: String) {
        store.values[USER_ID to STORE_NAME] = json.decodeFromString<PracticeGoalRead>(response)
    }

    /** ホームの一枚だけを起こす */
    private fun startCard(nav: Navigator) {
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
                        PracticeGoalCard()
                    }
                }
            }
        }
    }

    @Test
    fun `今週の本数と、週ごとの本数を見る`() {
        server.responses["practice-goal"] = goal(300)
        open()
        see("今週の本数")
        see("180")
        see("/ 300本")
        see("あと120本・残り2日")
        see("今月 72 / 1329本")
        see("2週連続で達成中")
        see("今週も達成すると3週連続です")
        // 今の目標が欄に入っていて、同じ値のままでは保存できない
        see("300")
        see("今月の目標は 1329本になります")
        compose.onNodeWithText("この目標にする").assertIsNotEnabled()
        screenshot("goal-ja")
        scrollSee("いちばん長い連続")
        scrollSee("4週")
        scrollSee("6週")
        scrollSee("線は、その週の目標です")
        compose.onNodeWithContentDescription("直近12週の、週ごとの本数の棒グラフ").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("数字で見る").performScrollTo().performClick()
        scrollSee("12/28 から")
        scrollSee("10/12 から")
        scrollSee("420")
        screenshot("goal-history-ja")
        assertEquals(300, (store.values[USER_ID to STORE_NAME] as PracticeGoalRead).weeklyArrows)
    }

    @Test
    fun `棒を押すと、その週の本数と目標を出す`() {
        server.responses["practice-goal"] = goal(300)
        open()
        val chart = compose.onNodeWithContentDescription("直近12週の、週ごとの本数の棒グラフ")
        chart.performScrollTo()
        // 右端の列が今週
        chart.performTouchInput { click(Offset(width - 12.dp.toPx(), height / 2f)) }
        scrollSee("12/28 からの週 180本(目標 300本)")
        // 左端の列は、目標を決める前の週
        chart.performTouchInput { click(Offset(40.dp.toPx(), height / 2f)) }
        scrollSee("10/12 からの週 0本")
    }

    @Test
    fun `目標を変える`() {
        server.responses["practice-goal"] = goal(300)
        server.responses["PUT practice-goal"] = goal(360)
        open()
        see("/ 300本")
        compose.onNodeWithText("1週間の本数").performTextReplacement("360")
        see("今月の目標は 1594本になります")
        tap("この目標にする")
        see("/ 360本")
        assertBody("""{"weekly_arrows":360}""")
        see("あと180本・残り2日")
        assertEquals(360, (store.values[USER_ID to STORE_NAME] as PracticeGoalRead).weeklyArrows)
        // 読み直さず、保存の応答をそのまま出す
        assertEquals(1, server.paths.count { it == "practice-goal" })
    }

    @Test
    fun `目標をやめる`() {
        server.responses["practice-goal"] = goal(300)
        server.responses["PUT practice-goal"] = goal(null)
        open()
        see("/ 300本")
        tap("目標をやめる")
        gone("今週の本数")
        assertBody("""{"weekly_arrows":null}""")
        gone("目標をやめる")
        compose.onNodeWithText("この目標にする").assertIsNotEnabled()
        // ホームには、もう出さない
        assertNull(store.values[USER_ID to STORE_NAME])
        // 前の週の目標と達成は残る
        scrollSee("達成した週")
    }

    @Test
    fun `目標を決めていない人が、初めて決める`() {
        server.responses["practice-goal"] = goal(null, streak = 0)
        server.responses["PUT practice-goal"] = goal(200, streak = 0)
        open()
        see("1週間の本数")
        compose.onAllNodesWithText("今週の本数").assertCountEquals(0)
        compose.onAllNodesWithText("目標をやめる").assertCountEquals(0)
        compose.onNodeWithText("この目標にする").assertIsNotEnabled()
        compose.onNodeWithText("1週間の本数").performTextReplacement("0")
        see("1〜5000の整数で入力してください")
        compose.onNodeWithText("この目標にする").assertIsNotEnabled()
        compose.onNodeWithText("1週間の本数").performTextReplacement("200")
        compose.onNodeWithText("この目標にする").assertIsEnabled()
        tap("この目標にする")
        see("/ 200本")
        assertBody("""{"weekly_arrows":200}""")
        compose.onAllNodesWithText("2週連続で達成中").assertCountEquals(0)
    }

    @Test
    fun `今週の目標を達成した`() {
        server.responses["practice-goal"] = goal(300, arrows = 310, streak = 3)
        open()
        see("今週の目標を達成しました")
        see("3週連続で達成中")
        compose.onAllNodesWithText("今週も達成すると4週連続です").assertCountEquals(0)
    }

    @Test
    fun `保存できなかったら知らせる`() {
        server.responses["practice-goal"] = goal(300)
        open()
        see("/ 300本")
        compose.onNodeWithText("1週間の本数").performTextReplacement("360")
        server.failWith = HttpStatusCode.InternalServerError
        tap("この目標にする")
        see("保存できませんでした。しばらくしてからやり直してください")
        see("/ 300本")
    }

    @Test
    fun `圏外なら、前に読んだ目標を出して知らせる`() {
        keep(goal(300))
        server.offline = true
        open()
        see("あと120本・残り2日")
        see("つながりませんでした。電波の届く所でやり直してください")
    }

    @Test
    @Config(qualifiers = ENGLISH_DARK)
    fun `英語と暗い色`() {
        server.responses["practice-goal"] = goal(300, arrows = 299)
        open("Set how many arrows to shoot in a week, and the home screen shows your count for this week and month. Only arrows recorded in games are counted.")
        see("Arrows this week")
        see("1 arrow to go, 2 days left")
        see("2 weeks in a row")
        see("This month 72 / 1329")
        screenshot("goal-en-dark")
    }

    @Test
    fun `ホームの一枚は、控えを出して読み直し、押すと目標の画面へ行く`() {
        keep(goal(300, arrows = 120))
        server.responses["practice-goal"] = goal(300)
        val nav = Navigator(mutableStateListOf(Route.Home))
        startCard(nav)
        see("今週の本数")
        // 控えの 120 本のあと、API から読み直した 180 本になる
        see("180")
        see("あと120本・残り2日")
        see("今月 72 / 1329本")
        screenshot("goal-card-ja")
        tap("今週の本数")
        assertEquals(Route.Goal, nav.current)
    }

    @Test
    fun `ホームの一枚は、目標を決めていない人には出さず、API も読まない`() {
        server.responses["practice-goal"] = goal(300)
        startCard(Navigator(mutableStateListOf(Route.Home)))
        requested("users/me")
        compose.onAllNodesWithText("今週の本数").assertCountEquals(0)
        assertFalse("practice-goal" in server.paths)
    }

    @Test
    fun `ホームの一枚は、週が明けた控えを読み直すまで出さない`() {
        keep(goal(300, weekEnd = "2026-12-27"))
        server.offline = true
        startCard(Navigator(mutableStateListOf(Route.Home)))
        requested("practice-goal")
        compose.onAllNodesWithText("今週の本数").assertCountEquals(0)
    }

    @Test
    fun `ホームの一枚は、ほかの端末で目標をやめていたら消える`() {
        keep(goal(300))
        server.responses["practice-goal"] = goal(null)
        startCard(Navigator(mutableStateListOf(Route.Home)))
        gone("今週の本数")
        compose.waitUntil(10_000) { store.values[USER_ID to STORE_NAME] == null }
    }

    @Test
    fun `本数と日数の数え方`() {
        assertEquals(1329, monthlyArrows(300, "2027-01-02"))
        assertEquals(1200, monthlyArrows(300, "2027-02-10"))
        assertEquals(2, daysLeft("2027-01-03", "2027-01-02"))
        assertEquals(1, daysLeft("2027-01-03", "2027-01-03"))
        assertEquals(0, daysLeft("2027-01-03", "2027-01-04"))
        // 2 等分の目盛りが整数になる上限
        assertEquals(2, axisMax(1))
        assertEquals(100, axisMax(99))
        assertEquals(420, axisMax(420))
        assertEquals(440, axisMax(421))
        assertEquals(5000, axisMax(5000))
    }
}

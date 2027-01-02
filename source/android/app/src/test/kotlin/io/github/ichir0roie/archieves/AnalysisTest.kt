package io.github.ichir0roie.archieves

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ichir0roie.archieves.api.ArrowGroup
import io.github.ichir0roie.archieves.api.ConditionScore
import io.github.ichir0roie.archieves.api.EndScoreSummary
import io.github.ichir0roie.archieves.api.GameKindOptions
import io.github.ichir0roie.archieves.api.RoundScoreSummary
import io.github.ichir0roie.archieves.api.StatisticsQuery
import io.github.ichir0roie.archieves.ui.analysis.AnalysisFilter
import io.github.ichir0roie.archieves.ui.analysis.FilterKey
import io.github.ichir0roie.archieves.ui.analysis.GroupOnTarget
import io.github.ichir0roie.archieves.ui.analysis.Period
import io.github.ichir0roie.archieves.ui.analysis.TrendAxis
import io.github.ichir0roie.archieves.ui.analysis.TrendPoint
import io.github.ichir0roie.archieves.ui.analysis.axisTicks
import io.github.ichir0roie.archieves.ui.analysis.compactDecimal
import io.github.ichir0roie.archieves.ui.analysis.comparableConditions
import io.github.ichir0roie.archieves.ui.analysis.dailyTrend
import io.github.ichir0roie.archieves.ui.analysis.groupOnTarget
import io.github.ichir0roie.archieves.ui.analysis.periodRange
import io.github.ichir0roie.archieves.ui.analysis.tickLabel
import io.github.ichir0roie.archieves.ui.analysis.valueOf
import io.github.ichir0roie.archieves.ui.analysis.valuesOf
import io.github.ichir0roie.archieves.ui.analysis.with
import io.ktor.http.HttpStatusCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.YearMonth

private fun round(
    id: Int,
    date: String,
    total: Int,
    arrows: Int = 36,
) = """{"round_id":$id,"game_id":$id,"number":1,"recorded_at":"$date","arrow_count":$arrows,"total_score":$total,
    "average_score":${total.toDouble() / arrows}}"""

private fun end(
    id: Int,
    date: String,
    total: Int,
) = """{"end_id":$id,"round_id":1,"number":$id,"recorded_at":"$date","arrow_count":6,"total_score":$total,
    "average_score":${total / 6.0}}"""

// テストの時計は 2027-01-02。その日の平均は 332、直近 5 ラウンドの平均は 318.8
private val ROUNDS =
    listOf(
        round(1, "2026-12-20", 300),
        round(2, "2026-12-20", 310),
        round(3, "2026-12-27", 320),
        round(4, "2027-01-02", 330),
        round(5, "2027-01-02", 334),
    ).joinToString(",", "[", "]")

private val ENDS =
    listOf(
        end(1, "2026-12-20", 50),
        end(2, "2026-12-20", 52),
        end(3, "2027-01-02", 55),
        end(4, "2027-01-02", 57),
        end(5, "2027-01-02", 56),
    ).joinToString(",", "[", "]")

private const val ROUND_STATS = """{"count":5,"total":1594,"min":300,"max":334,"average":318.8,"median":320}"""
private const val END_STATS = """{"count":30,"total":1594,"min":44,"max":58,"average":53.13,"median":53.5}"""
private const val POINT_STATS = """{"count":180,"total":1594,"min":0,"max":10,"average":8.86,"median":9}"""
private const val NO_STATS = """{"count":0,"total":0,"min":null,"max":null,"average":null,"median":null}"""

private const val KINDS =
    """{"bow_types":["recurve"],"distances_m":[30,70],"target_types":["122cm","80cm"],"end_sizes":[6],
    "round_sizes":[6],"game_sizes":[1,2],"places":["市営アーチェリー場"],"venues":["indoor","outdoor"],
    "weathers":["sunny"],"wind_speeds":[],"wind_directions":[]}"""
private const val NO_KINDS =
    """{"bow_types":[],"distances_m":[],"target_types":[],"end_sizes":[],"round_sizes":[],"game_sizes":[],
    "places":[],"venues":[],"weathers":[],"wind_speeds":[],"wind_directions":[]}"""

private const val DISTRIBUTION =
    """[{"score":11,"count":20},{"score":10,"count":40},{"score":9,"count":50},{"score":8,"count":30},
    {"score":7,"count":20},{"score":6,"count":10},{"score":5,"count":5},{"score":4,"count":2},
    {"score":3,"count":1},{"score":2,"count":0},{"score":1,"count":0},{"score":0,"count":2}]"""

/** 屋内外は比べられる(二つある)。天気は一つしか無いので出ない */
private const val CONDITIONS =
    """[{"condition":"venue","value":"outdoor","game_count":2,"arrow_count":144,"average_score":8.8},
    {"condition":"venue","value":"indoor","game_count":1,"arrow_count":36,"average_score":9.2},
    {"condition":"weather","value":"sunny","game_count":1,"arrow_count":72,"average_score":8.9}]"""

private fun analysis(conditions: String = CONDITIONS) =
    """{"arrow_count":180,"distribution":$DISTRIBUTION,
    "groups":[
        {"bow_type":"recurve","distance_m":70,"target_type":"122cm","arrow_count":144,"average_score":8.9,
         "positioned_count":120,"center_x_cm":3.2,"center_y_cm":-1.5,"spread_cm":14.6,"is_off_center":true},
        {"bow_type":"recurve","distance_m":30,"target_type":"80cm","arrow_count":36,"average_score":9.2,
         "positioned_count":0,"center_x_cm":null,"center_y_cm":null,"spread_cm":null,"is_off_center":null}],
    "steadiness":[{"end_size":6,"end_count":30,"average":53.13,"lower":51,"upper":55.5}],
    "by_end":[{"number":1,"arrow_count":30,"average_score":8.52},{"number":2,"arrow_count":30,"average_score":8.91},
        {"number":3,"arrow_count":30,"average_score":8.83},{"number":4,"arrow_count":30,"average_score":9.02},
        {"number":5,"arrow_count":30,"average_score":8.94},{"number":6,"arrow_count":30,"average_score":8.95}],
    "halves":{"first":8.75,"second":8.97},
    "conditions":$conditions}"""

private const val NO_ANALYSIS =
    """{"arrow_count":0,"distribution":[],"groups":[],"steadiness":[],"by_end":[],"halves":null,"conditions":[]}"""

private val PATHS =
    listOf(
        "statistics/rounds/summary",
        "statistics/ends/summary",
        "statistics/points/summary",
        "statistics/rounds",
        "statistics/ends",
        "statistics/analysis",
    )

/** 統計の画面 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = JAPANESE)
class AnalysisTest : AppHarness() {
    /**
     * その絞り込みの応答を決める。
     *
     * @param query パスの後ろに付く絞り込み("?distance_m=70")。空なら絞らない
     */
    private fun serve(
        query: String = "",
        analysis: String = analysis(),
    ) {
        server.responses["statistics/game-kinds"] = KINDS
        server.responses["statistics/rounds/summary$query"] = ROUND_STATS
        server.responses["statistics/ends/summary$query"] = END_STATS
        server.responses["statistics/points/summary$query"] = POINT_STATS
        server.responses["statistics/rounds$query"] = ROUNDS
        server.responses["statistics/ends$query"] = ENDS
        server.responses["statistics/analysis$query"] = analysis
    }

    private fun serveNothing() {
        server.responses["statistics/game-kinds"] = NO_KINDS
        server.responses["statistics/rounds/summary"] = NO_STATS
        server.responses["statistics/ends/summary"] = NO_STATS
        server.responses["statistics/points/summary"] = NO_STATS
        server.responses["statistics/rounds"] = "[]"
        server.responses["statistics/ends"] = "[]"
        server.responses["statistics/analysis"] = NO_ANALYSIS
    }

    private fun open() {
        start()
        tap("統計")
        see("統計ダッシュボード")
    }

    /** 期間の「その他」を押す。下のバーの「その他」と同じ語なので、役で見分ける */
    private fun tapCustomPeriod() {
        val tab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        compose.onNode(hasText("その他") and !tab).performClick()
    }

    /** 画面の外(下の方・横に送る絞り込みの先)にあるものを、見える所まで送って確かめる */
    private fun seeBelow(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()
    }

    /**
     * 送った要求のパス(絞り込みを含む)。FakeServer の記録は、要求を受けたスレッドから足される、ただの並び。
     * この画面は 7 つの要求を同時に送り、その最中に読むので、スレッドの間で守られているエンジンの記録から読む
     */
    private val paths: List<String>
        get() = server.engine.requestHistory.toList().map { it.url.encodedPathAndQuery.removePrefix("/api/v1/") }

    /** その絞り込みで、6 つの口を全部読むまで待つ */
    private fun requested(query: String) = compose.waitUntil(10_000) { PATHS.all { "$it$query" in paths } }

    private fun count(path: String) = paths.count { it == path }

    @Test
    fun `まとめ・グラフ・分析を見る`() {
        serve()
        open()
        see("ラウンド合計点")
        see("318.8")
        see("エンド合計点")
        see("53.1")
        see("矢1本あたり")
        see("8.9")
        compose.onAllNodesWithText("最小").assertCountEquals(3)
        // 選べる値のある欄だけが並ぶ
        see("弓の種類")
        see("距離")
        screenshot("analysis-ja")
        seeBelow("場所・天気・風で絞る")

        seeBelow("1/2: 332.0点(2件の平均)。この日までの流れ 318.8点")
        seeBelow("直近5日ぶんの平均")
        compose
            .onNodeWithContentDescription("日ごとのラウンド平均の推移を示す線グラフ\n1/2: 332.0点(2件の平均)。この日までの流れ 318.8点")
            .assertIsDisplayed()
        tap("エンド平均")
        seeBelow("1/2: 56.0点(3件の平均)。この日までの流れ 54.0点")
        tap("矢1本の平均")
        seeBelow("1/2: 9.2点(2件の平均)。この日までの流れ 8.9点")

        seeBelow("点の内訳")
        seeBelow("50本 28%")
        seeBelow("矢の集まり方")
        seeBelow("リカーブ・70m・122cm(標準)")
        seeBelow("平均8.9点(144本)")
        seeBelow("右に3.2cm・上に1.5cm")
        seeBelow("半径14.6cmに、およそ6割が入る")
        seeBelow("中心がはっきりずれています。照準を直すと点が伸びそうです")
        compose.onNodeWithContentDescription("集まりの中心と広がりを重ねた的").assertIsDisplayed()
        screenshot("analysis-sections-ja")
        seeBelow("リカーブ・30m・80cm")
        seeBelow("位置を記録した矢がありません(数字だけの入力では位置が残りません)")

        seeBelow("エンドのいつもの幅")
        seeBelow("6本のエンド(30回)")
        seeBelow("51〜55.5点")
        seeBelow("平均53.1点")
        seeBelow("何エンド目かごとの平均")
        seeBelow("前半 8.75点、後半 8.97点")
        seeBelow("1エンド目")
        seeBelow("8.52 30本")
        seeBelow("場所・天気・風ごとの平均")
        seeBelow("屋内外")
        seeBelow("屋外")
        seeBelow("8.80 144本")
        // 一つの値しか無い状況(天気)は、比べられないので出さない
        compose.onAllNodesWithText("晴れ").assertCountEquals(0)
    }

    @Test
    @Config(qualifiers = ENGLISH_DARK)
    fun `英語と暗い配色で見る`() {
        serve()
        start()
        tap("Statistics")
        see("Statistics dashboard")
        see("Total points per round")
        seeBelow("1/2: 332.0 pts (average of 2). Trend up to this day 318.8 pts")
        seeBelow("Average of the last 5 days")
        seeBelow("Recurve, 70m, 122cm (standard)")
        seeBelow("Average 8.9 (144 arrows)")
        seeBelow("3.2cm right, 1.5cm high")
        seeBelow("Average by place, weather and wind")
        seeBelow("Outdoor")
        // グラフが入る所まで戻す
        seeBelow("Chart axis")
        screenshot("analysis-en-dark")
    }

    @Test
    fun `ゲームが無ければ、まとめも絞り込みも出さない`() {
        serveNothing()
        open()
        see("表示できるラウンドがありません")
        see("全期間")
        compose.onAllNodesWithText("弓の種類").assertCountEquals(0)
        compose.onAllNodesWithText("場所・天気・風で絞る").assertCountEquals(0)
        compose.onAllNodesWithText("ラウンド合計点").assertCountEquals(0)
        compose.onAllNodesWithText("点の内訳").assertCountEquals(0)
    }

    @Test
    fun `種別・期間・場所と天気で絞ると、その絞り込みで読み直す`() {
        val plain = analysis(conditions = "[]")
        serve()
        serve("?distance_m=70", plain)
        serve("?start=2026-01-02&end=2027-01-02&distance_m=70", plain)
        serve("?start=2026-12-02&end=2027-01-02&distance_m=70", plain)
        serve("?start=2026-12-02&end=2027-01-02&distance_m=70&venue=outdoor", plain)
        serve("?start=2026-12-02&end=2027-01-02&venue=outdoor", plain)
        open()
        requested("")

        tap("距離")
        tap("70m")
        requested("?distance_m=70")
        see("距離: 70m")

        tap("直近1年")
        requested("?start=2026-01-02&end=2027-01-02&distance_m=70")
        tap("直近1か月")
        requested("?start=2026-12-02&end=2027-01-02&distance_m=70")

        seeBelow("場所・天気・風で絞る")
        tap("場所・天気・風で絞る")
        see("選ぶと、それを書いたゲームだけになります")
        // 入力の画面と同じ並び(屋外が先)で、記録にあるものだけ
        see("市営アーチェリー場")
        see("晴れ")
        compose.onAllNodesWithText("風の強さ").assertCountEquals(0)
        tap("屋外")
        requested("?start=2026-12-02&end=2027-01-02&distance_m=70&venue=outdoor")
        tap("閉じる")
        // 選んだものが、開くボタンに出る
        seeBelow("屋外")

        seeBelow("距離: 70m")
        tap("距離: 70m")
        tap("すべて")
        requested("?start=2026-12-02&end=2027-01-02&venue=outdoor")
        see("距離")
        // 選べる値は、絞り込みを変えても読み直さない
        assertEquals(1, count("statistics/game-kinds"))
    }

    @Test
    fun `開始月と終了月を選ぶ`() {
        serve()
        serve("?start=2026-01-02&end=2027-01-02")
        serve("?start=2026-11-01")
        serve("?start=2026-11-01&end=2026-12-31")
        serve("?start=2026-10-01&end=2026-10-31")
        open()
        requested("")
        tap("直近1年")
        tapCustomPeriod()
        see("開始月")
        see("終了月")
        compose.onAllNodesWithText("指定なし").assertCountEquals(2)

        compose.onAllNodesWithText("指定なし")[0].performClick()
        see("2027")
        // 先の年へは送れない
        tapLabel("前の年")
        see("2026")
        tap("11月")
        requested("?start=2026-11-01")
        see("2026年11月")

        // 残る「指定なし」は終了月
        tap("指定なし")
        tapLabel("前の年")
        tap("12月")
        requested("?start=2026-11-01&end=2026-12-31")
        see("2026年12月")

        // 開始月より前の終了月を選んだら、開始月も同じ月にする
        tap("2026年12月")
        tap("10月")
        requested("?start=2026-10-01&end=2026-10-31")
        compose.onAllNodesWithText("2026年10月").assertCountEquals(2)

        // プリセットに戻すと、選んだ月は忘れる
        val before = count("statistics/rounds")
        tap("全期間")
        compose.waitUntil(10_000) { count("statistics/rounds") == before + 1 }
        compose.onAllNodesWithText("開始月").assertCountEquals(0)
        tapCustomPeriod()
        compose.onAllNodesWithText("指定なし").assertCountEquals(2)
    }

    @Test
    fun `ゲームが変わったら、選べる値から読み直す`() {
        serve()
        open()
        // 読み終える前に知らせると、送る前の要求が取り消されて数が合わない
        see("ラウンド合計点")
        assertEquals(1, count("statistics/game-kinds"))
        app.notifyGamesChanged()
        compose.waitUntil(10_000) { count("statistics/game-kinds") == 2 && count("statistics/analysis") == 2 }
    }

    @Test
    fun `読めなかったら知らせて、やり直せる`() {
        serve()
        start()
        see("統計")
        server.failWith = HttpStatusCode.InternalServerError
        tap("統計")
        see("読み込めませんでした。しばらくしてからやり直してください")
        compose.onAllNodesWithText("ラウンド合計点").assertCountEquals(0)

        server.failWith = null
        tap("もう一度読み込む")
        see("ラウンド合計点")
    }

    // ---- 画面を通さない決まり ----

    @Test
    fun `期間のプリセットは、今日から戻った日から今日まで`() {
        val today = LocalDate.parse("2027-03-31")
        assertEquals(null to null, periodRange(AnalysisFilter(), today))
        assertEquals("2026-03-31" to "2027-03-31", periodRange(AnalysisFilter(Period.YEAR), today))
        // 2/31 は無いので、その月の末日にする
        assertEquals("2027-02-28" to "2027-03-31", periodRange(AnalysisFilter(Period.MONTH), today))
        assertEquals(
            "2028-02-29" to "2028-03-29",
            periodRange(AnalysisFilter(Period.MONTH), LocalDate.parse("2028-03-29")),
        )
    }

    @Test
    fun `選んだ月は、月の初めの日から末日まで`() {
        val today = LocalDate.parse("2027-01-02")
        val february = YearMonth.of(2026, 2)
        val custom = AnalysisFilter(Period.YEAR).withStartMonth(february).withEndMonth(february)
        assertEquals(Period.CUSTOM, custom.period)
        assertEquals("2026-02-01" to "2026-02-28", periodRange(custom, today))
        assertEquals("2026-02-01" to null, periodRange(custom.withEndMonth(null), today))
        assertEquals(null to "2026-02-28", periodRange(custom.withStartMonth(null), today))

        // 逆さになる月を選んだら、もう片方を合わせる
        val later = custom.withStartMonth(YearMonth.of(2026, 5))
        assertEquals(YearMonth.of(2026, 5), later.endMonth)
        val earlier = custom.withEndMonth(YearMonth.of(2025, 12))
        assertEquals(YearMonth.of(2025, 12), earlier.startMonth)

        // プリセットに戻したら、選んだ月は忘れる
        assertEquals(AnalysisFilter(Period.ALL), custom.withPeriod(Period.ALL))
        assertEquals(
            StatisticsQuery(
                start = "2026-02-01",
                end = "2026-02-28",
                distanceM = 70,
            ),
            custom.copy(kinds = StatisticsQuery(distanceM = 70)).query(today),
        )
    }

    @Test
    fun `絞り込みの欄を選び直す`() {
        var kinds = StatisticsQuery()
        val chosen =
            mapOf(
                FilterKey.BOW_TYPE to "recurve",
                FilterKey.DISTANCE to "70",
                FilterKey.TARGET_TYPE to "122cm",
                FilterKey.END_SIZE to "6",
                FilterKey.ROUND_SIZE to "5",
                FilterKey.GAME_SIZE to "2",
                FilterKey.PLACE to "市営アーチェリー場",
                FilterKey.VENUE to "outdoor",
                FilterKey.WEATHER to "rain",
                FilterKey.WIND_SPEED to "strong",
                FilterKey.WIND_DIRECTION to "left",
            )
        for ((key, value) in chosen) kinds = kinds.with(key, value)
        assertEquals(
            StatisticsQuery(
                bowType = "recurve",
                distanceM = 70,
                targetType = "122cm",
                endSize = 6,
                roundSize = 5,
                gameSize = 2,
                place = "市営アーチェリー場",
                venue = "outdoor",
                weather = "rain",
                windSpeed = "strong",
                windDirection = "left",
            ),
            kinds,
        )
        assertEquals(chosen, FilterKey.entries.associateWith { kinds.valueOf(it) })
        for (key in FilterKey.entries) kinds = kinds.with(key, null)
        assertEquals(StatisticsQuery(), kinds)
    }

    @Test
    fun `屋内外・天気・風の選択肢は、入力の画面と同じ並びにする`() {
        val options =
            GameKindOptions(
                bowTypes = listOf("recurve"),
                distancesM = listOf(30, 70),
                targetTypes = emptyList(),
                endSizes = emptyList(),
                roundSizes = emptyList(),
                gameSizes = emptyList(),
                places = listOf("B", "A"),
                venues = listOf("indoor", "outdoor"),
                weathers = listOf("snow", "sunny"),
                windSpeeds = listOf("strong", "calm"),
                windDirections = listOf("shifting", "head"),
            )
        assertEquals(listOf("30", "70"), options.valuesOf(FilterKey.DISTANCE))
        assertEquals(listOf("B", "A"), options.valuesOf(FilterKey.PLACE))
        assertEquals(listOf("outdoor", "indoor"), options.valuesOf(FilterKey.VENUE))
        assertEquals(listOf("sunny", "snow"), options.valuesOf(FilterKey.WEATHER))
        assertEquals(listOf("calm", "strong"), options.valuesOf(FilterKey.WIND_SPEED))
        assertEquals(listOf("head", "shifting"), options.valuesOf(FilterKey.WIND_DIRECTION))
    }

    private fun roundOf(
        date: String,
        total: Int,
        arrows: Int,
    ) = RoundScoreSummary(
        roundId = 1,
        gameId = 1,
        number = 1,
        recordedAt = date,
        arrowCount = arrows,
        totalScore = total,
    )

    private fun endOf(
        date: String,
        total: Int,
    ) = EndScoreSummary(
        endId = 1,
        roundId = 1,
        number = 1,
        recordedAt = date,
        arrowCount = 6,
        totalScore = total,
    )

    @Test
    fun `推移は日ごとに均し、直近5日ぶんの平均を添える`() {
        // 日付の順に並んでいなくてもよい
        val rounds =
            listOf(
                roundOf("2026-12-03", 300, 36),
                roundOf("2026-12-01", 280, 36),
                roundOf("2026-12-01", 100, 12),
                roundOf("2026-12-02", 0, 0),
            )
        assertEquals(
            listOf(
                TrendPoint("2026-12-01", 190.0, 2, 190.0),
                TrendPoint("2026-12-02", 0.0, 1, 380.0 / 3),
                TrendPoint("2026-12-03", 300.0, 1, 170.0),
            ),
            dailyTrend(TrendAxis.ROUND, rounds, emptyList()),
        )
        // 1 本平均は本数で重みを付け、矢の無いラウンドは数えない
        assertEquals(
            listOf(
                TrendPoint("2026-12-01", 380.0 / 48, 2, 380.0 / 48),
                TrendPoint("2026-12-03", 300.0 / 36, 1, 680.0 / 84),
            ),
            dailyTrend(TrendAxis.POINT, rounds, emptyList()),
        )
        assertEquals(emptyList<TrendPoint>(), dailyTrend(TrendAxis.END, rounds, emptyList()))

        // 6 日目の流れには、1 日目を入れない
        val ends = (1..6).map { endOf("2026-12-0$it", it * 10) }
        val trend = dailyTrend(TrendAxis.END, rounds, ends)
        assertEquals(listOf(10.0, 15.0, 20.0, 25.0, 30.0, 40.0), trend.map { it.smoothed })
        assertEquals(listOf(10.0, 20.0, 30.0, 40.0, 50.0, 60.0), trend.map { it.value })
    }

    @Test
    fun `縦軸の目盛りは、値の動く範囲をきりのよい刻みで挟む`() {
        assertEquals(listOf(300.0, 310.0, 320.0, 330.0, 340.0), axisTicks(listOf(305.0, 320.0, 332.0)))
        // 値が一つでも、軸の幅をつぶさない
        assertEquals(listOf(8.4, 8.6), axisTicks(listOf(8.5)))
        assertEquals(listOf(50.0, 52.0, 54.0, 56.0), axisTicks(listOf(51.0, 56.0)))
        // 0 より下には伸ばさない
        assertEquals(listOf(0.0, 0.1), axisTicks(listOf(0.0)))
        assertEquals(listOf("300", "8.4", "0.25", "0"), listOf(300.0, 8.4, 0.25, 0.0).map(::tickLabel))
    }

    @Test
    fun `集まりを的の上の割合に直し、比べられる状況だけを残す`() {
        val group =
            ArrowGroup(
                bowType = "recurve",
                distanceM = 70,
                targetType = "122cm",
                arrowCount = 72,
                averageScore = 8.5,
                positionedCount = 72,
                centerXCm = 3.05,
                centerYCm = -6.1,
                spreadCm = 12.2,
                isOffCenter = false,
            )
        val onTarget = groupOnTarget(group)!!
        assertEquals(
            GroupOnTarget(0.525, 0.45, 0.1),
            GroupOnTarget(onTarget.x.round3(), onTarget.y.round3(), onTarget.radius.round3()),
        )
        assertNull(groupOnTarget(group.copy(spreadCm = null)))

        fun condition(
            name: String,
            value: String,
        ) = ConditionScore(name, value, 1, 36, 8.0)
        val rows = listOf(condition("venue", "outdoor"), condition("weather", "sunny"), condition("venue", "indoor"))
        assertEquals(listOf("venue" to listOf(rows[0], rows[2])), comparableConditions(rows))

        assertEquals(listOf("51", "55.5", "8.9"), listOf(51.0, 55.5, 8.86).map(::compactDecimal))
    }

    private fun Double.round3() = Math.round(this * 1000) / 1000.0
}

package io.github.ichir0roie.archieves.api

// 統計の口

/**
 * 統計の絞り込み。null の欄では絞らない。
 *
 * @property start 数える最初の日(yyyy-MM-dd)
 * @property end 数える最後の日(yyyy-MM-dd)。この日も数える
 */
data class StatisticsQuery(
    val start: String? = null,
    val end: String? = null,
    val bowType: String? = null,
    val distanceM: Int? = null,
    val targetType: String? = null,
    val endSize: Int? = null,
    val roundSize: Int? = null,
    val gameSize: Int? = null,
    val place: String? = null,
    val venue: Venue? = null,
    val weather: Weather? = null,
    val windSpeed: WindSpeed? = null,
    val windDirection: WindDirection? = null,
)

private fun StatisticsQuery.parameters(): Array<Pair<String, Any?>> =
    arrayOf(
        "start" to start,
        "end" to end,
        "bow_type" to bowType,
        "distance_m" to distanceM,
        "target_type" to targetType,
        "end_size" to endSize,
        "round_size" to roundSize,
        "game_size" to gameSize,
        "place" to place,
        "venue" to venue,
        "weather" to weather,
        "wind_speed" to windSpeed,
        "wind_direction" to windDirection,
    )

/** 絞り込みに選べる種別の値(本人の記録にあるもの) */
suspend fun ArchievesApi.gameKindOptions(): GameKindOptions = get("statistics/game-kinds")

/** ラウンドごとの合計 */
suspend fun ArchievesApi.roundScores(query: StatisticsQuery): List<RoundScoreSummary> = get("statistics/rounds", *query.parameters())

/** ラウンドの合計の、最小・最大・平均・中央値 */
suspend fun ArchievesApi.roundScoreStatistics(query: StatisticsQuery): ScoreStatistics =
    get("statistics/rounds/summary", *query.parameters())

/** エンドごとの合計 */
suspend fun ArchievesApi.endScores(query: StatisticsQuery): List<EndScoreSummary> = get("statistics/ends", *query.parameters())

/** エンドの合計の、最小・最大・平均・中央値 */
suspend fun ArchievesApi.endScoreStatistics(query: StatisticsQuery): ScoreStatistics = get("statistics/ends/summary", *query.parameters())

/** 矢一本の点の、最小・最大・平均・中央値 */
suspend fun ArchievesApi.pointScoreStatistics(query: StatisticsQuery): ScoreStatistics =
    get("statistics/points/summary", *query.parameters())

/** 改善のための分析(点の内訳・矢の集まり方・エンドの順・状況ごと) */
suspend fun ArchievesApi.scoreAnalysis(query: StatisticsQuery): ScoreAnalysis = get("statistics/analysis", *query.parameters())

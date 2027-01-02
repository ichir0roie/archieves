package io.github.ichir0roie.archieves.ui

import io.github.ichir0roie.archieves.api.GameRead
import io.github.ichir0roie.archieves.api.GameScoreSummary

/** 一覧に出す、一年分のゲーム。year が null なら、まだ一つも無い */
data class ScoreLog(
    val years: List<Int>,
    val year: Int?,
    val months: List<Month>,
) {
    data class Month(
        val month: Int,
        val games: List<Game>,
    )

    data class Game(
        val id: Int,
        val day: Int,
        val summary: GameScoreSummary?,
    )

    val olderYear: Int? get() = years.getOrNull(years.indexOf(year) + 1)
    val newerYear: Int? get() = years.getOrNull(years.indexOf(year) - 1)
}

/** 新しい月・新しい日が先。同じ日のゲームは API の順(作った順)のまま並べる */
fun monthsOf(
    games: List<GameRead>,
    scores: List<GameScoreSummary>,
): List<ScoreLog.Month> {
    val scoreByGame = scores.associateBy { it.gameId }
    // recorded_at は yyyy-MM-dd
    return games
        .sortedByDescending { it.recordedAt }
        .groupBy { it.recordedAt.substring(5, 7).toInt() }
        .map { (month, monthGames) ->
            ScoreLog.Month(
                month,
                monthGames.map { ScoreLog.Game(it.id, it.recordedAt.substring(8, 10).toInt(), scoreByGame[it.id]) },
            )
        }
}

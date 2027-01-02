package io.github.ichir0roie.archieves.ui.diary

import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.DiaryRead
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.ui.parseInstant
import java.time.YearMonth
import java.time.ZoneId

/** 日記の最大の長さ。API の app/core/diary.py の MAX_DIARY_LENGTH と揃える */
const val MAX_DIARY_LENGTH = 10_000

/** 入力の画面に出す直近の件数 */
const val RECENT_DIARY_LIMIT = 10

/** 一覧に出す、一年分の日記。year が null なら、まだ一つも無い */
data class DiaryLog(
    val years: List<Int>,
    val year: Int?,
    val months: List<Month>,
) {
    /**
     * @property key 開閉を覚える名前(yyyy-MM)
     * @property month 1〜12。日時を読めなかった日記の組は null
     */
    data class Month(
        val key: String,
        val month: Int?,
        val diaries: List<DiaryRead>,
    )

    val olderYear: Int? get() = years.getOrNull(years.indexOf(year) + 1)
    val newerYear: Int? get() = years.getOrNull(years.indexOf(year) - 1)
}

/**
 * 一年分の日記を月に分ける。API が新しい順で返すので、月も中身もその順のまま。
 * 年は API が日本時間で切るが、月は Web と同じく手元の時刻で分ける
 */
fun diaryMonthsOf(
    diaries: List<DiaryRead>,
    zone: ZoneId = ZoneId.systemDefault(),
): List<DiaryLog.Month> =
    diaries
        .groupBy { diary -> parseInstant(diary.createdAt)?.let { YearMonth.from(it.atZone(zone)) } }
        .map { (month, monthDiaries) ->
            DiaryLog.Month(
                key = month?.toString().orEmpty(),
                month = month?.monthValue,
                diaries = monthDiaries,
            )
        }

/** 書く・直す・消すのに失敗したときの知らせの文 */
val LoadFailure.writeMessage: Int
    get() =
        when (this) {
            LoadFailure.OFFLINE -> R.string.load_offline
            LoadFailure.NOT_REGISTERED -> R.string.load_not_registered
            LoadFailure.UNAVAILABLE -> R.string.load_unavailable
            LoadFailure.REJECTED, LoadFailure.SERVER -> R.string.diary_send_failed
        }

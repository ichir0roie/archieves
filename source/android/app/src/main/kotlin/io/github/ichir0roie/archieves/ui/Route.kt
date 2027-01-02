package io.github.ichir0roie.archieves.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.toMutableStateList
import androidx.navigation3.runtime.NavKey
import io.github.ichir0roie.archieves.AppContainer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 画面の行き先。開いている画面の並び(戻る順)を、プロセスが落ちても戻せるよう JSON にできる形にする */
@Serializable
sealed interface Route : NavKey {
    // ---- 下のバーに並べる画面 ----
    @Serializable
    data object Home : Route

    @Serializable
    data object ScoreLog : Route

    @Serializable
    data object Analysis : Route

    @Serializable
    data object Diary : Route

    @Serializable
    data object More : Route

    // ---- ゲーム ----

    /**
     * @property backfillDate あとから入力の日付(yyyy-MM-dd)。無ければ今の日時で付ける
     * @property matchId 参加する試合
     */
    @Serializable
    data class GameSetup(
        val backfillDate: String? = null,
        val matchId: String? = null,
    ) : Route

    @Serializable
    data object ScoreEntry : Route

    @Serializable
    data class ScoreSheet(
        val gameId: Int,
    ) : Route

    /** 写真モードで撮ったゲームの、元の写真の一覧 */
    @Serializable
    data class GamePhotos(
        val gameId: Int,
    ) : Route

    /** ゴミ箱に入れたゲーム */
    @Serializable
    data object Trash : Route

    // ---- 練習 ----
    @Serializable
    data object TodayMenu : Route

    @Serializable
    data object Goal : Route

    @Serializable
    data object SightMarks : Route

    /** 日記の一覧(下のバーの Diary は、書く画面) */
    @Serializable
    data object DiaryList : Route

    // ---- 試合 ----
    @Serializable
    data object MatchList : Route

    @Serializable
    data object MatchNew : Route

    @Serializable
    data class Match(
        val matchId: String,
    ) : Route

    // ---- 人 ----
    /** @property matchId 試合から来たときの、その試合の id。その試合のゲームだけで並べる */
    @Serializable
    data class Ranking(
        val matchId: String? = null,
    ) : Route

    /** 人が公開しているスコア(Web の /score-share) */
    @Serializable
    data class SharedScores(
        val gameIds: List<Int>,
    ) : Route

    /** @property userId null なら本人 */
    @Serializable
    data class Profile(
        val userId: Int? = null,
    ) : Route

    @Serializable
    data object ProfileSettings : Route

    @Serializable
    data class Organization(
        val organizationId: Int,
    ) : Route

    // ---- 知らせ・設定 ----
    @Serializable
    data object Announcements : Route

    @Serializable
    data object Guide : Route

    @Serializable
    data object Feedback : Route

    @Serializable
    data object Settings : Route

    @Serializable
    data object Finances : Route
}

/** 下のバーに並べる画面。この順に並べる */
val TOP_LEVEL_ROUTES: List<Route> = listOf(Route.Home, Route.ScoreLog, Route.Analysis, Route.Diary, Route.More)

/** 開いている画面の並びと、その動かし方 */
class Navigator(
    val stack: SnapshotStateList<Route>,
) {
    val current: Route get() = stack.last()

    fun go(route: Route) {
        stack.add(route)
    }

    /** いちばん下(ホーム)からは戻らない。そこからの戻るは、OS がアプリを閉じる */
    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    /** 今の画面を、戻り先に残さずに置き換える(設定 → 入力、入力 → スコア) */
    fun replace(route: Route) {
        stack[stack.lastIndex] = route
    }

    /**
     * 今の画面を閉じて route を出す。すぐ下が同じ画面なら、重ねずにそこへ戻る
     * (スコア → 編集 → 終了で、同じスコアの画面を二つ重ねない)
     */
    fun finishTo(route: Route) {
        if (stack.getOrNull(stack.lastIndex - 1) == route) back() else replace(route)
    }

    /** 下のバーで画面を替える。ホームの上に一つだけ重ね、戻るとホームに戻る */
    fun switchTo(route: Route) {
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        if (route != Route.Home) stack.add(route)
    }
}

private val RouteJson = Json

@Composable
fun rememberNavigator(): Navigator =
    rememberSaveable(
        saver =
            listSaver(
                save = { navigator -> navigator.stack.map { RouteJson.encodeToString<Route>(it) } },
                restore = { saved -> Navigator(saved.map { RouteJson.decodeFromString<Route>(it) }.toMutableStateList()) },
            ),
    ) {
        Navigator(mutableStateListOf(Route.Home))
    }

val LocalNav = staticCompositionLocalOf<Navigator> { error("Navigator が無い") }
val LocalApp = staticCompositionLocalOf<AppContainer> { error("AppContainer が無い") }

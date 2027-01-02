package io.github.ichir0roie.archieves.ui.goal

import androidx.lifecycle.viewModelScope
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.api.PracticeGoalRead
import io.github.ichir0roie.archieves.api.practiceGoal
import io.github.ichir0roie.archieves.api.savePracticeGoal
import io.github.ichir0roie.archieves.data.StoreKey
import io.github.ichir0roie.archieves.data.storeKey
import io.github.ichir0roie.archieves.state.Attempt
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.state.Loadable
import io.github.ichir0roie.archieves.ui.ScreenModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

// 練習の目標の決まり。Web の source/front/src/lib/practiceGoal.ts と揃える

/** 週の目標の上限。API の app/core/practice_goals.py と揃える */
const val MAX_WEEKLY_ARROWS = 5000

/**
 * 練習の目標の控え。目標を決めていなければ null。ホームの一枚は、これがある人(目標を決めた人)にだけ出し、
 * 無い人には API も叩かない
 */
val PRACTICE_GOAL: StoreKey<PracticeGoalRead?> = storeKey("practice-goal") { null }

/**
 * 週の目標を、今月の日数に延ばした本数。月の目標は API が同じ式で返す。これは入力の途中に見せるためのもの。
 *
 * @param today 手元の今日(yyyy-MM-dd)
 */
fun monthlyArrows(
    weeklyArrows: Int,
    today: String,
): Int = (weeklyArrows * LocalDate.parse(today).lengthOfMonth() / 7.0).roundToInt()

/** 終わりの日(yyyy-MM-dd)までの、今日を含めた日数。過ぎていれば 0 */
fun daysLeft(
    end: String,
    today: String,
): Int = maxOf(0, ChronoUnit.DAYS.between(LocalDate.parse(today), LocalDate.parse(end)).toInt() + 1)

/** 目標に対する割合(0〜1)。超えたら 1 で止める */
fun goalFraction(
    arrows: Int,
    goal: Int,
): Float = minOf(1f, arrows.toFloat() / goal)

/** 週の始まりの日(yyyy-MM-dd)を「月/日」にする */
fun monthDay(date: String): String = LocalDate.parse(date).let { "${it.monthValue}/${it.dayOfMonth}" }

/** 目標の保存の具合 */
data class GoalSaving(
    val saving: Boolean = false,
    val failure: LoadFailure? = null,
)

/**
 * 練習の目標。目標の画面と、ホームの一枚(PracticeGoalCard)が使う。
 *
 * @param readAlways 控えが無くても API から読む(目標の画面)。ホームの一枚は、控えのある人だけ読み直す
 */
class GoalModel(
    app: AppContainer,
    private val readAlways: Boolean,
) : ScreenModel(app) {
    val goal = MutableStateFlow(Loadable<PracticeGoalRead>())
    val saving = MutableStateFlow(GoalSaving())
    private var job: Job? = null

    init {
        if (readAlways) open()
        // ゲームを足した・変えた・消したら、本数が変わる。gamesChanged ははじめに今の番号を流すので、それは飛ばす
        viewModelScope.launch { app.gamesChanged.drop(1).collect { open() } }
    }

    /** 控えをすぐに出し、裏で API から読み直す */
    fun open() {
        viewModelScope.launch {
            val cached = app.userId?.let { app.store.load(it, PRACTICE_GOAL) }
            // 週が明けていれば、控えの本数は先週のもの。読み直すまで出さない
            val fresh = cached?.takeIf { it.week.end >= app.clock().date }
            if (fresh != null || !readAlways) goal.update { it.copy(value = fresh) }
            if (cached != null || readAlways) reload()
        }
    }

    fun reload() {
        job?.cancel()
        job = goal.load("練習の目標を読めなかった") { keep(app.api.practiceGoal()) }
    }

    /** @param weeklyArrows null なら目標をやめる */
    fun save(weeklyArrows: Int?) {
        if (saving.value.saving) return
        saving.value = GoalSaving(saving = true)
        viewModelScope.launch {
            when (val result = app.calls.attempt("練習の目標を保存できなかった") { keep(app.api.savePracticeGoal(weeklyArrows)) }) {
                is Attempt.Done -> {
                    // 保存の応答をそのまま使い、読み直さない
                    job?.cancel()
                    goal.value = Loadable(result.value)
                    saving.value = GoalSaving()
                }
                is Attempt.Failed -> saving.value = GoalSaving(failure = result.failure)
            }
        }
    }

    private suspend fun keep(read: PracticeGoalRead): PracticeGoalRead {
        app.userId?.let { userId -> app.store.save(userId, PRACTICE_GOAL, read.takeIf { it.weeklyArrows != null }) }
        return read
    }
}

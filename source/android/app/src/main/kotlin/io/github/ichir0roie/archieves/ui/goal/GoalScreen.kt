package io.github.ichir0roie.archieves.ui.goal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.then
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.PracticeGoalRead
import io.github.ichir0roie.archieves.api.PracticeWeek
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.ui.DigitsOnly
import io.github.ichir0roie.archieves.ui.ErrorText
import io.github.ichir0roie.archieves.ui.LoadStatus
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.SectionTitle
import io.github.ichir0roie.archieves.ui.intIn

/** 保存できなかったときの知らせの文 */
private val LoadFailure.saveMessage: Int
    get() = if (this == LoadFailure.OFFLINE) R.string.load_offline else R.string.goal_save_failed

/** 練習の目標。週の射数を決めて、今週・今月の本数と、続けて達成した週を見る */
@Composable
fun GoalScreen() {
    val app = LocalApp.current
    val model = viewModel { GoalModel(app, readAlways = true) }
    val loaded by model.goal.collectAsStateWithLifecycle()
    val saving by model.saving.collectAsStateWithLifecycle()
    val goal = loaded.value
    val today = app.clock().date
    Page(title = stringResource(R.string.nav_goal)) { padding ->
        PullToRefreshBox(
            // 初めの読み込みは LoadStatus が出す
            isRefreshing = loaded.loading && goal != null,
            onRefresh = model::reload,
            modifier = Modifier.padding(padding),
        ) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Muted(stringResource(R.string.goal_description))
                if (goal == null || loaded.failure != null) {
                    LoadStatus(loaded, onRetry = model::reload)
                }
                if (goal != null) {
                    if (goal.weeklyArrows != null) {
                        Panel {
                            PracticeGoalProgress(goal, today)
                            NextStreak(goal)
                        }
                    }
                    // 目標を変えた・やめたら、欄を新しい目標に合わせ直す
                    key(goal.weeklyArrows) {
                        GoalForm(
                            weeklyArrows = goal.weeklyArrows,
                            today = today,
                            saving = saving,
                            onSave = model::save,
                        )
                    }
                    GoalHistory(goal)
                }
            }
        }
    }
}

/** 今週も達成すると続く週の数。続いていて、今週がまだのときだけ */
@Composable
private fun NextStreak(goal: PracticeGoalRead) {
    val thisWeek = goal.recentWeeks.lastOrNull() ?: return
    if (goal.streakWeeks == 0 || thisWeek.achieved) return
    Text(
        text = pluralStringResource(R.plurals.goal_next_streak, goal.streakWeeks + 1, goal.streakWeeks + 1),
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun GoalForm(
    weeklyArrows: Int?,
    today: String,
    saving: GoalSaving,
    onSave: (Int?) -> Unit,
) {
    val state = rememberTextFieldState(weeklyArrows?.toString().orEmpty())
    val value = state.intIn(1..MAX_WEEKLY_ARROWS)
    // 空は、まだ決めていないだけなので誤りにしない
    val invalid = value == null && state.text.isNotEmpty()
    Panel {
        OutlinedTextField(
            state = state,
            label = { Text(stringResource(R.string.goal_weekly)) },
            isError = invalid,
            supportingText =
                when {
                    invalid -> {
                        { Text(stringResource(R.string.setup_integer_error, 1, MAX_WEEKLY_ARROWS)) }
                    }
                    value != null -> {
                        { Text(stringResource(R.string.goal_monthly_hint, monthlyArrows(value, today))) }
                    }
                    else -> null
                },
            lineLimits = TextFieldLineLimits.SingleLine,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            inputTransformation = InputTransformation.maxLengthReject(MAX_WEEKLY_ARROWS.toString().length).then(DigitsOnly),
            modifier = Modifier.fillMaxWidth(),
        )
        Muted(stringResource(R.string.goal_change_hint))
        saving.failure?.let { ErrorText(stringResource(it.saveMessage)) }
        Button(
            onClick = { value?.let(onSave) },
            enabled = !saving.saving && value != null && value != weeklyArrows,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.goal_save)) }
        if (weeklyArrows != null) {
            OutlinedButton(
                onClick = { onSave(null) },
                enabled = !saving.saving,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.goal_stop)) }
        }
    }
}

/** 達成の記録と、直近の週ごとの本数 */
@Composable
private fun GoalHistory(goal: PracticeGoalRead) {
    var showingTable by rememberSaveable { mutableStateOf(false) }
    Panel {
        SectionTitle(stringResource(R.string.goal_history))
        if (goal.achievedWeeks > 0) {
            Row(Modifier.fillMaxWidth()) {
                Record(
                    label = stringResource(R.string.goal_best_streak),
                    weeks = goal.bestStreakWeeks,
                    modifier = Modifier.weight(1f),
                )
                Record(
                    label = stringResource(R.string.goal_achieved_weeks),
                    weeks = goal.achievedWeeks,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        WeeklyArrowsChart(goal.recentWeeks)
        if (goal.recentWeeks.any { it.goal != null }) {
            Muted(stringResource(R.string.goal_chart_goal_key))
        }
        TextButton(onClick = { showingTable = !showingTable }) { Text(stringResource(R.string.goal_table_show)) }
        if (showingTable) {
            WeekTable(goal.recentWeeks)
        }
    }
}

@Composable
private fun Record(
    label: String,
    weeks: Int,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Muted(label)
        Text(
            text = pluralStringResource(R.plurals.goal_weeks, weeks, weeks),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** 週ごとの本数と目標を、数字で。新しい週が先 */
@Composable
private fun WeekTable(weeks: List<PracticeWeek>) {
    val achievedStyle =
        SpanStyle(
            color = MaterialTheme.colorScheme.tertiary,
            fontWeight = FontWeight.SemiBold,
        )
    val none = stringResource(R.string.none)
    val achieved = stringResource(R.string.goal_table_achieved)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Muted(
                text = stringResource(R.string.goal_table_week),
                modifier = Modifier.weight(1.3f),
            )
            Muted(
                text = stringResource(R.string.goal_table_arrows),
                modifier = Modifier.weight(1f),
            )
            Muted(
                text = stringResource(R.string.goal_table_goal),
                modifier = Modifier.weight(1.3f),
            )
        }
        HorizontalDivider()
        for (week in weeks.asReversed()) {
            Row(Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.goal_table_from, monthDay(week.start)),
                    modifier = Modifier.weight(1.3f),
                )
                Text(
                    text = week.arrows.toString(),
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text =
                        buildAnnotatedString {
                            append(week.goal?.toString() ?: none)
                            if (week.achieved) withStyle(achievedStyle) { append(" $achieved") }
                        },
                    modifier = Modifier.weight(1.3f),
                )
            }
        }
    }
}

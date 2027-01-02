package io.github.ichir0roie.archieves.ui.goal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.PracticeGoalRead
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.Route

/**
 * ホームに出す、今週の目標と本数。押すと目標の画面へ行く。目標を決めていない人には何も出さない。
 * 目標は自分で読む(控えをすぐ出し、裏で読み直す)ので、置くだけでよい
 */
@Composable
fun PracticeGoalCard(modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val model = viewModel(key = "practice-goal-card") { GoalModel(app, readAlways = false) }
    // ホームに戻るたびに控えから出し直す(目標の画面で変えて戻ったときも、新しい目標になる)
    LaunchedEffect(model) { model.open() }
    val loaded by model.goal.collectAsStateWithLifecycle()
    val goal = loaded.value?.takeIf { it.weeklyArrows != null && it.week.goal != null && it.month.goal != null } ?: return
    val label = stringResource(R.string.goal_card_label)
    Panel(
        // 押すと何が起きるかを読み上げる。中の本数は、そのまま読み上げる
        modifier =
            modifier.semantics {
                onClick(
                    label = label,
                    action = null,
                )
            },
        onClick = { nav.go(Route.Goal) },
    ) {
        PracticeGoalProgress(goal, app.clock().date)
    }
}

/**
 * 今週・今月の本数と目標、続けて達成している週の数。目標を決めていなければ何も出さない。
 *
 * @param today 手元の今日(yyyy-MM-dd)。週の残りの日数を数える
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PracticeGoalProgress(
    goal: PracticeGoalRead,
    today: String,
) {
    val weekGoal = goal.week.goal ?: return
    val monthGoal = goal.month.goal ?: return
    val arrows = goal.week.arrows
    val achieved = arrows >= weekGoal
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.goal_this_week),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (goal.streakWeeks > 0) {
                Text(
                    text = pluralStringResource(R.plurals.goal_streak, goal.streakWeeks, goal.streakWeeks),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    modifier =
                        Modifier
                            .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                            .padding(horizontal = 10.dp, vertical = 2.dp),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = arrows.toString(),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.alignByBaseline(),
            )
            Text(
                text = stringResource(R.string.goal_of_goal, weekGoal),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.alignByBaseline(),
            )
        }
        // 本数は文字で出しているので、棒は読み上げない
        Box(
            Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(goalFraction(arrows, weekGoal))
                    .fillMaxHeight()
                    .background(
                        color = if (achieved) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                        shape = CircleShape,
                    ),
            )
        }
        Text(
            text =
                if (achieved) {
                    stringResource(R.string.goal_achieved)
                } else {
                    val left = weekGoal - arrows
                    val days = daysLeft(goal.week.end, today)
                    stringResource(
                        R.string.goal_remaining,
                        pluralStringResource(R.plurals.goal_arrows, left, left),
                        pluralStringResource(R.plurals.goal_days, days, days),
                    )
                },
            style = MaterialTheme.typography.bodySmall,
        )
        Muted(stringResource(R.string.goal_month, goal.month.arrows, monthGoal))
    }
}

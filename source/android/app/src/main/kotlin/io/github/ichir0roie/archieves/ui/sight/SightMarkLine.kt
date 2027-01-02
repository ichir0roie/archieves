package io.github.ichir0roie.archieves.ui.sight

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Route
import io.github.ichir0roie.archieves.ui.formatDate

/**
 * 選んだ弓・距離の、前回の照準。ゲーム設定・記入の画面の、距離の近くに小さく一行だけ出す(ゲームを始めるのには
 * 要らない)。その場で書く・書き直すこともできる。
 *
 * @param withLink 目盛り帳の画面へのボタンも出す。記入の途中では、画面を離れさせないので出さない
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SightMarkLine(
    bowType: String,
    distanceM: Int,
    withLink: Boolean,
    modifier: Modifier = Modifier,
) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val model = viewModel(key = "sight-mark-line") { SightMarksModel(app, readAlways = false) }
    // 画面に戻るたびに控えから出し直す(目盛り帳の画面で書いて戻ったときも、新しい値になる)
    LaunchedEffect(model) { model.open() }
    val marks by model.marks.collectAsStateWithLifecycle()
    val latest = latestSightMark(marks.value.orEmpty(), bowType, distanceM)
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (latest != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Muted(stringResource(R.string.sight_latest))
                Text(
                    text = latest.value,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                )
                Muted(formatDate(latest.recordedOn))
            }
        }
        TextButton(onClick = { model.edit(SightMarkEdit.Write(bowType, distanceM, latest?.value)) }) {
            Text(stringResource(if (latest != null) R.string.sight_rewrite else R.string.sight_write))
        }
        if (withLink) {
            TextButton(onClick = { nav.go(Route.SightMarks) }) { Text(stringResource(R.string.nav_sight_marks)) }
        }
    }
    SightMarkDialog(model)
}

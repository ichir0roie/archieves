package io.github.ichir0roie.archieves.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.EndSheetRead
import io.github.ichir0roie.archieves.api.GameSheetRead
import io.github.ichir0roie.archieves.api.RoundSheetRead
import io.github.ichir0roie.archieves.core.score.MAX_RING_SCORE
import io.github.ichir0roie.archieves.core.score.MISS_SCORE
import io.github.ichir0roie.archieves.core.score.X_SCORE
import io.github.ichir0roie.archieves.core.score.scoreToInt
import io.github.ichir0roie.archieves.core.score.scoreToLabel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScoreSheetScreen(
    game: OpenGame,
    actions: AppActions,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(game.sheet.value?.recordedAt ?: stringResource(R.string.score_sheet)) },
                navigationIcon = {
                    TextButton(onClick = actions.closeGame) { Text(stringResource(R.string.back)) }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { LoadStatus(game.sheet, onRetry = { actions.openGame(game.id) }) }
            val sheet = game.sheet.value ?: return@LazyColumn
            item { Totals(sheet) }
            sheet.comment?.let { item { Note(stringResource(R.string.score_sheet_comment), it) } }
            items(sheet.rounds, key = { it.id }) { RoundTable(it) }
            sheet.aiComment?.let { item { Note(stringResource(R.string.score_sheet_ai_comment), it.body) } }
        }
    }
}

@Composable
private fun Totals(sheet: GameSheetRead) {
    val scores = sheet.rounds.flatMap { round -> round.ends.flatMap { end -> end.points.map { it.score } } }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.score_sheet_game_total),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = scores.sumOf(::scoreToInt).toString(),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                listOf(X_SCORE, MAX_RING_SCORE, MISS_SCORE)
                    .map(::scoreToLabel)
                    .joinToString("   ") { label -> "$label ${scores.count { scoreToLabel(it) == label }}" },
            )
        }
    }
}

@Composable
private fun RoundTable(round: RoundSheetRead) {
    Panel {
        Text(
            text = stringResource(R.string.score_sheet_round, round.number),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = stringResource(R.string.score_sheet_round_setting, round.distanceM, round.targetType),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        round.comment?.let { Text(it) }
        Row(Modifier.padding(top = 8.dp)) {
            Cell("")
            Box(Modifier.weight(round.endSize.toFloat()))
            Cell(stringResource(R.string.score_sheet_subtotal), TOTAL_WEIGHT, muted = true)
            Cell(stringResource(R.string.score_sheet_total), TOTAL_WEIGHT, muted = true)
        }
        var total = 0
        for (end in round.ends) {
            total += end.total
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            EndRow(end, round.endSize, total)
        }
    }
}

private val EndSheetRead.total: Int get() = points.sumOf { scoreToInt(it.score) }

private const val TOTAL_WEIGHT = 1.4f

@Composable
private fun EndRow(
    end: EndSheetRead,
    endSize: Int,
    runningTotal: Int,
) {
    Row(
        modifier = Modifier.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cell(end.number.toString(), muted = true)
        // 取り込んだ記録には、決めた矢数と違うエンドがある。足りない分は空け、多い分は詰めて全部出す
        Row(Modifier.weight(endSize.toFloat())) {
            end.points.forEach { ArrowChip(it.score) }
            repeat(endSize - end.points.size) { Box(Modifier.weight(1f)) }
        }
        Cell(end.total.toString(), TOTAL_WEIGHT)
        Cell(runningTotal.toString(), TOTAL_WEIGHT, bold = true)
    }
    end.comment?.let {
        Text(
            text = it,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(bottom = 6.dp),
        )
    }
}

@Composable
private fun RowScope.Cell(
    text: String,
    weight: Float = 1f,
    muted: Boolean = false,
    bold: Boolean = false,
) {
    Text(
        text = text,
        modifier = Modifier.weight(weight),
        textAlign = TextAlign.Center,
        maxLines = 1,
        style = if (muted) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyLarge,
        color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
        fontWeight = if (bold) FontWeight.Bold else null,
    )
}

/** 矢の点を、的の帯の色に載せて出す */
@Composable
private fun RowScope.ArrowChip(score: Int) {
    val (ring, ink) = ringColors(score)
    Text(
        text = scoreToLabel(score),
        modifier =
            Modifier
                .weight(1f)
                .padding(horizontal = 1.dp)
                .background(ring, CircleShape)
                .border(1.dp, Color(0xFF6A7080), CircleShape)
                .padding(vertical = 4.dp),
        color = ink,
        textAlign = TextAlign.Center,
        maxLines = 1,
        fontWeight = FontWeight.Bold,
    )
}

// Web の globals.css の .ring-* と揃える。的の色なので、暗い配色でも変えない
private val LightInk = Color(0xFFFFFFFF)
private val DarkInk = Color(0xFF1D2027)

private fun ringColors(score: Int): Pair<Color, Color> =
    when {
        score >= 9 -> Color(0xFFF2C230) to DarkInk
        score >= 7 -> Color(0xFFE2463A) to LightInk
        score >= 5 -> Color(0xFF3A8FE0) to LightInk
        score >= 3 -> DarkInk to LightInk
        score >= 1 -> LightInk to DarkInk
        else -> Color(0xFFD4D7DD) to DarkInk
    }

@Composable
private fun Note(
    title: String,
    body: String,
) {
    Panel {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = body,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun Panel(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(16.dp)) { content() }
    }
}

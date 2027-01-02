package io.github.ichir0roie.archieves.ui.score

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.EndSheetRead
import io.github.ichir0roie.archieves.api.RoundSheetRead
import io.github.ichir0roie.archieves.core.score.MAX_COMMENT_LENGTH
import io.github.ichir0roie.archieves.core.score.scoreToInt
import io.github.ichir0roie.archieves.core.score.scoreToLabel
import io.github.ichir0roie.archieves.ui.CommentFilledIcon
import io.github.ichir0roie.archieves.ui.CommentIcon
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.RingLine
import io.github.ichir0roie.archieves.ui.SectionTitle
import io.github.ichir0roie.archieves.ui.TextDialog
import io.github.ichir0roie.archieves.ui.entry.rememberFullSheetState
import io.github.ichir0roie.archieves.ui.entry.targetLabel
import io.github.ichir0roie.archieves.ui.ringColors

private val EndSheetRead.total: Int get() = points.sumOf { scoreToInt(it.score) }

private const val TOTAL_WEIGHT = 1.4f

/**
 * コメントを書くアイコン。押すと同じ文を入れた窓が開き、保存すると書き換える(空にすると消す)。
 *
 * @param title コメントを付ける先(「エンド 3」など)
 * @param body 保存済みのコメント
 */
@Composable
fun CommentButton(
    title: String,
    body: String?,
    onSave: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    IconButton(
        onClick = { editing = true },
        modifier = modifier,
    ) {
        Icon(
            imageVector = if (body == null) CommentIcon else CommentFilledIcon,
            contentDescription = stringResource(R.string.comment_add, title),
            tint = if (body == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
        )
    }
    if (editing) {
        TextDialog(
            title = stringResource(R.string.comment_dialog_title, title),
            label = stringResource(R.string.score_sheet_comment),
            initial = body.orEmpty(),
            maxLength = MAX_COMMENT_LENGTH,
            onDismiss = { editing = false },
            onSave = {
                editing = false
                onSave(it)
            },
        )
    }
}

/**
 * ラウンドの点数表(エンドごとの矢・小計・累計)と、ラウンド・エンドのコメント。
 * エンドの行を押すと、そのエンドの矢だけを的に描いたシートを開く。エンドのコメントはそこで書く。
 *
 * @param onSaveRoundComment 渡せばコメントを書ける(本人のスコア)。渡さなければ読むだけ(公開のスコア)
 * @param endPhoto エンドの的の後ろに敷く、補正した写真。無ければ敷かない
 */
@Composable
fun RoundScoreSheet(
    round: RoundSheetRead,
    roundComment: String?,
    endComment: (endId: Int) -> String?,
    modifier: Modifier = Modifier,
    onSaveRoundComment: ((String) -> Unit)? = null,
    onSaveEndComment: ((endId: Int, body: String) -> Unit)? = null,
    endPhoto: @Composable (endId: Int) -> TargetPhoto? = { null },
) {
    var openEndId by rememberSaveable { mutableStateOf<Int?>(null) }
    Panel(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SectionTitle(stringResource(R.string.score_sheet_round, round.number))
                Muted(
                    stringResource(
                        R.string.score_sheet_round_setting,
                        round.distanceM,
                        targetLabel(round.targetType),
                    ),
                )
            }
            if (onSaveRoundComment != null) {
                CommentButton(
                    title = stringResource(R.string.score_sheet_round, round.number),
                    body = roundComment,
                    onSave = onSaveRoundComment,
                )
            }
        }
        roundComment?.let { Text(it) }
        Column {
            Row {
                Cell("")
                // 取り込んだラウンドはアプリの既定と違う矢数のことがあるので、列は定数でなくラウンドに合わせる
                Box(Modifier.weight(round.endSize.toFloat()))
                Cell(stringResource(R.string.score_sheet_subtotal), TOTAL_WEIGHT, muted = true)
                Cell(stringResource(R.string.score_sheet_total), TOTAL_WEIGHT, muted = true)
            }
            var total = 0
            for (end in round.ends) {
                total += end.total
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                EndRow(
                    end = end,
                    endSize = round.endSize,
                    runningTotal = total,
                    comment = endComment(end.id),
                    onOpen = { openEndId = end.id },
                )
            }
        }
    }
    round.ends.firstOrNull { it.id == openEndId }?.let { end ->
        EndSheet(
            title = stringResource(R.string.score_sheet_round_end, round.number, end.number),
            end = end,
            comment = endComment(end.id),
            photo = endPhoto(end.id),
            onSaveComment = onSaveEndComment?.let { save -> { body: String -> save(end.id, body) } },
            onClose = { openEndId = null },
        )
    }
}

@Composable
private fun EndRow(
    end: EndSheetRead,
    endSize: Int,
    runningTotal: Int,
    comment: String?,
    onOpen: () -> Unit,
) {
    Column(
        Modifier.clickable(
            onClickLabel = stringResource(R.string.score_sheet_open_end, end.number),
            role = Role.Button,
            onClick = onOpen,
        ),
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
        comment?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
    }
}

/** 一エンドの矢の点数と合計、その矢だけを描いた的。位置の無い矢(数字だけの入力)は的に描かない */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun EndSheet(
    title: String,
    end: EndSheetRead,
    comment: String?,
    photo: TargetPhoto?,
    onSaveComment: ((String) -> Unit)?,
    onClose: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberFullSheetState(),
    ) {
        Column(
            modifier =
                Modifier
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle(
                    text = title,
                    modifier = Modifier.weight(1f),
                )
                if (onSaveComment != null) {
                    CommentButton(
                        title = title,
                        body = comment,
                        onSave = onSaveComment,
                    )
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                end.points.forEach { ScoreChip(it.score) }
                Text(
                    text = stringResource(R.string.score_sheet_subtotal),
                    modifier = Modifier.padding(start = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = end.total.toString(),
                    fontWeight = FontWeight.Bold,
                )
            }
            comment?.let { Text(it) }
            if (photo != null || end.points.any { hasPosition(it.x, it.y) }) {
                ArrowMap(
                    points = end.points.map { it.x to it.y },
                    label = stringResource(R.string.score_sheet_end_map),
                    photo = photo,
                    modifier = Modifier.widthIn(max = 420.dp).align(Alignment.CenterHorizontally),
                )
            } else {
                Muted(stringResource(R.string.score_sheet_end_no_position))
            }
            OutlinedButton(
                onClick = onClose,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.close)) }
        }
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

/** 矢の点を、的の帯の色に載せて出す(表の中。列の幅に合わせる) */
@Composable
private fun RowScope.ArrowChip(score: Int) {
    ScoreChip(
        score = score,
        modifier = Modifier.weight(1f).padding(horizontal = 1.dp),
    )
}

/** 矢の点を、的の帯の色に載せて出す */
@Composable
fun ScoreChip(
    score: Int,
    modifier: Modifier = Modifier,
) {
    val (ring, ink) = ringColors(score)
    Text(
        text = scoreToLabel(score),
        modifier =
            modifier
                .widthIn(min = 32.dp)
                .background(ring, CircleShape)
                .border(1.dp, RingLine, CircleShape)
                .padding(vertical = 4.dp),
        color = ink,
        textAlign = TextAlign.Center,
        maxLines = 1,
        fontWeight = FontWeight.Bold,
    )
}

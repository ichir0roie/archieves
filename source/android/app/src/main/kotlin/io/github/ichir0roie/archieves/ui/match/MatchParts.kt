package io.github.ichir0roie.archieves.ui.match

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.ichir0roie.archieves.R

// 試合の画面がいくつかで使う部品

/** 「合計 N本 (6本 × 6エンド × 2ラウンド)」 */
@Composable
fun matchArrowSummary(
    endSize: Int,
    roundSize: Int,
    gameSize: Int,
): String {
    val total = endSize * roundSize * gameSize
    return pluralStringResource(R.plurals.setup_summary, total, total, endSize, roundSize, gameSize)
}

/** 「3 ゲーム」 */
@Composable
fun matchGameCount(count: Int): String = pluralStringResource(R.plurals.match_game_count, count, count)

/** 主催・参加の印 */
@Composable
fun MatchTag(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier =
            Modifier
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.secondaryContainer)
                .padding(horizontal = 10.dp, vertical = 2.dp),
    )
}

/** 試合のタイトル・内容の欄。試合を作る画面と、作った人が直す窓で使う */
@Composable
fun MatchInfoFields(
    title: TextFieldState,
    description: TextFieldState,
    enabled: Boolean = true,
) {
    OutlinedTextField(
        state = title,
        label = { Text(stringResource(R.string.match_info_title)) },
        placeholder = { Text(stringResource(R.string.match_info_title_placeholder)) },
        enabled = enabled,
        lineLimits = TextFieldLineLimits.SingleLine,
        inputTransformation = InputTransformation.maxLengthTrim(MATCH_TITLE_MAX_LENGTH),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        state = description,
        label = { Text(stringResource(R.string.match_info_description)) },
        placeholder = { Text(stringResource(R.string.match_info_description_placeholder)) },
        enabled = enabled,
        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = 8),
        inputTransformation = InputTransformation.maxLengthTrim(MATCH_DESCRIPTION_MAX_LENGTH),
        modifier = Modifier.fillMaxWidth(),
    )
}

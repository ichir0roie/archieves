package io.github.ichir0roie.archieves.ui.diary

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.DiaryRead

/**
 * 日記の一件。日付を上に、本文を下に置く。入力の画面の直近と、一覧で使う。
 *
 * @param date 日付の出し方は、置く所で変わる(月の見出しの下では「日 時:分」だけ)
 * @param onEdit 渡すと、日付の横に編集のボタンを出す(本人の日記だけ)
 */
@Composable
fun DiaryCell(
    diary: DiaryRead,
    date: String,
    modifier: Modifier = Modifier,
    onEdit: (() -> Unit)? = null,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(bottom = 16.dp)) {
            Row(
                // 編集のボタンは、押せる広さを自分で持つ。無いときは、その分を余白で取る
                modifier =
                    Modifier.padding(
                        start = 16.dp,
                        end = 4.dp,
                        top = if (onEdit == null) 16.dp else 0.dp,
                        bottom = if (onEdit == null) 4.dp else 0.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = date,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (onEdit != null) {
                    TextButton(onClick = onEdit) { Text(stringResource(R.string.edit)) }
                }
            }
            Text(
                text = diary.body,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }
}

package io.github.ichir0roie.archieves.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.core.score.ScoreDraft

/** 入力の途中のゲームの知らせ。圏外で送れなかったゲームも、ここから続きを開いて送り直す */
@Composable
fun DraftCard(draft: ScoreDraft) {
    val app = LocalApp.current
    val nav = LocalNav.current
    var confirming by rememberSaveable { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.draft_title),
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = pluralStringResource(R.plurals.draft_summary, draft.arrowCount, draft.sheet.recordedAt, draft.arrowCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(onClick = { confirming = true }) { Text(stringResource(R.string.draft_discard)) }
                Button(onClick = { nav.go(Route.ScoreEntry) }) { Text(stringResource(R.string.draft_resume)) }
            }
        }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            text = { Text(stringResource(R.string.draft_discard_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirming = false
                        app.drafts.discard()
                    },
                ) { Text(stringResource(R.string.draft_discard)) }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

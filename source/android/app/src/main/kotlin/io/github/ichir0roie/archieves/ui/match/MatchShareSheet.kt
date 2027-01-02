package io.github.ichir0roie.archieves.ui.match

import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.QrCode
import io.github.ichir0roie.archieves.ui.entry.matchTitle
import io.github.ichir0roie.archieves.ui.entry.rememberFullSheetState
import io.github.ichir0roie.archieves.ui.shareText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 「コピーしました」を出しておく時間 */
private const val COPIED_MS = 2000L

private enum class Copied {
    CODE,
    URL,
}

/**
 * 試合に参加してもらうための QR・コードと、共有・コピーのボタン。QR と共有する文は、Web の試合の画面の URL。
 * 試合の画面から開く
 *
 * @param title 試合のタイトル。共有の窓の見出しに出す。無ければ「試合 <コード>」
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MatchShareSheet(
    matchId: String,
    onDismiss: () -> Unit,
    title: String? = null,
) {
    val app = LocalApp.current
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val url = matchShareUrl(app.api.siteUrl, matchId)
    val name = matchTitle(matchId, title)
    var copied by remember { mutableStateOf<Copied?>(null) }
    LaunchedEffect(copied) {
        if (copied != null) {
            delay(COPIED_MS)
            copied = null
        }
    }

    fun copy(
        kind: Copied,
        text: String,
    ) {
        scope.launch {
            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(name, text)))
            copied = kind
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberFullSheetState(),
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.match_share_open),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.fillMaxWidth(),
            )
            QrCode(
                text = url,
                description = stringResource(R.string.match_share_qr),
                modifier = Modifier.widthIn(max = 280.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)),
            )
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Muted(stringResource(R.string.match_share_code))
                SelectionContainer {
                    Text(
                        text = matchId,
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                    )
                }
                SelectionContainer { Muted(url) }
            }
            Button(
                onClick = { context.shareText(url, name) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Filled.Share,
                    contentDescription = null,
                    modifier = Modifier.padding(end = ButtonDefaults.IconSpacing).size(ButtonDefaults.IconSize),
                )
                Text(stringResource(R.string.match_share_send))
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            ) {
                OutlinedButton(onClick = { copy(Copied.CODE, matchId) }) {
                    Text(stringResource(if (copied == Copied.CODE) R.string.match_share_copied else R.string.match_share_copy_code))
                }
                OutlinedButton(onClick = { copy(Copied.URL, url) }) {
                    Text(stringResource(if (copied == Copied.URL) R.string.match_share_copied else R.string.match_share_copy_url))
                }
            }
        }
    }
}

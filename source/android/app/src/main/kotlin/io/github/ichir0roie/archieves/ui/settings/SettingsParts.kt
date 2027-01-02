package io.github.ichir0roie.archieves.ui.settings

import android.content.ClipData
import android.content.ClipDescription
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.billing.Billing
import io.github.ichir0roie.archieves.billing.Payment
import io.github.ichir0roie.archieves.state.Attempt
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.ui.ErrorText
import io.github.ichir0roie.archieves.ui.shareText
import kotlinx.coroutines.launch

// 設定と収支の画面が使う部品

/** 書き込みに失敗したときの知らせの文 */
val LoadFailure.writeMessage: Int
    get() = if (this == LoadFailure.OFFLINE) R.string.load_offline else R.string.settings_failed

/** 支払いを済ませてから API に書いた結果 */
sealed interface Paid<out T> {
    data class Done<T>(
        val value: T,
    ) : Paid<T>

    /** 本人が支払いをやめた。何も変えていない */
    data object Cancelled : Paid<Nothing>

    /** @property message 知らせの文 */
    data class Failed(
        val message: Int,
    ) : Paid<Nothing>
}

/**
 * お金のかかる書き込み。先に端末で支払いを済ませ、支払えたときだけ API に書く。
 *
 * @param what ログに残す、何をしようとしたか
 */
suspend fun <T> AppContainer.payThenWrite(
    what: String,
    pay: suspend Billing.() -> Payment,
    write: suspend () -> T,
): Paid<T> =
    when (billing.pay()) {
        Payment.Done ->
            when (val result = calls.attempt(what, write)) {
                is Attempt.Done -> Paid.Done(result.value)
                is Attempt.Failed -> Paid.Failed(result.failure.writeMessage)
            }
        Payment.Cancelled -> Paid.Cancelled
        Payment.Failed -> Paid.Failed(R.string.settings_payment_failed)
    }

/** 設定の一覧の、まとまりの見出し */
@Composable
fun SettingsSection(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier =
            Modifier
                .padding(start = 16.dp, top = 20.dp, end = 16.dp, bottom = 4.dp)
                .semantics { heading() },
    )
}

/**
 * 設定の一覧の一行。
 *
 * @param supporting 今の値など、下に小さく出す文
 * @param external 外のページを開く行。開き先が外だと分かるよう、矢印を添える
 * @param destructive 取り消せない操作の行
 */
@Composable
fun SettingsRow(
    title: String,
    onClick: () -> Unit,
    supporting: String? = null,
    external: Boolean = false,
    destructive: Boolean = false,
    enabled: Boolean = true,
) {
    ListItem(
        onClick = onClick,
        enabled = enabled,
        supportingContent = supporting?.let { { Text(it) } },
        trailingContent =
            if (external) {
                {
                    Text(
                        text = "↗",
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                }
            } else {
                null
            },
    ) {
        Text(
            text = title,
            color = if (destructive) MaterialTheme.colorScheme.error else Color.Unspecified,
        )
    }
}

/** 名前と額・数を、左右に分けて出す一行 */
@Composable
fun AmountRow(
    label: String,
    value: String,
    strong: Boolean = false,
) {
    val weight = if (strong) FontWeight.Bold else null
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = label,
            fontWeight = weight,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            fontWeight = weight,
        )
    }
}

/**
 * 並べた中から一つを選ぶ一行(窓の中で使う)。
 *
 * @param trailing 右に添える文(額など)
 */
@Composable
fun ChoiceRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    trailing: String? = null,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .selectable(
                    selected = selected,
                    role = Role.RadioButton,
                    onClick = onClick,
                ).padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
        )
        Text(
            text = label,
            modifier = Modifier.weight(1f),
        )
        trailing?.let { Text(it) }
    }
}

/**
 * 確かめてから進める操作の窓。進めている間はボタンを押せなくし、失敗は窓の中で知らせる。
 *
 * @param failure 失敗の知らせの文
 * @param destructive 取り消せない操作
 */
@Composable
fun ActionDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    busy: Boolean = false,
    failure: Int? = null,
    destructive: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                failure?.let { ErrorText(stringResource(it)) }
                Text(message)
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = !busy,
                colors =
                    if (destructive) {
                        ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    } else {
                        ButtonDefaults.textButtonColors()
                    },
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !busy,
            ) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** 重ねた紙。値をコピーする(material-icons-core に無い) */
val CopyIcon: ImageVector by lazy {
    ImageVector
        .Builder(
            name = "Copy",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(9f, 8f)
            horizontalLineTo(19f)
            verticalLineTo(21f)
            horizontalLineTo(9f)
            close()
        }.path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            // 後ろの紙は、手前の紙に隠れない上と左の辺だけ
            moveTo(15f, 4f)
            horizontalLineTo(5f)
            verticalLineTo(17f)
        }.build()
}

/** 人に見せない値(トークン・キー)をクリップボードへ写す。OS が、写した中身を画面に出さないようにする */
suspend fun Clipboard.copySensitive(
    label: String,
    text: String,
) {
    val clip = ClipData.newPlainText(label, text)
    // 定数は Android 13 から。それより前の OS にも、同じ名前で伝える
    val sensitive =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ClipDescription.EXTRA_IS_SENSITIVE
        } else {
            "android.content.extra.IS_SENSITIVE"
        }
    clip.description.extras = PersistableBundle().apply { putBoolean(sensitive, true) }
    setClipEntry(clip.toClipEntry())
}

/**
 * 読むだけの値と、そのコピー・共有のボタン。
 *
 * @param snackbar コピーしたことを知らせる先
 * @param shareable ほかのアプリへ渡すボタンも出す
 */
@Composable
fun CopyableValue(
    label: String,
    value: String,
    snackbar: SnackbarHostState,
    shareable: Boolean = true,
) {
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val copied = stringResource(R.string.settings_copied)
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            SelectionContainer(Modifier.weight(1f)) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
            }
            IconButton(
                onClick = {
                    scope.launch {
                        clipboard.copySensitive(label, value)
                        // Android 13 からは OS がコピーしたことを知らせるので、重ねて出さない
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) snackbar.showSnackbar(copied)
                    }
                },
            ) {
                Icon(
                    imageVector = CopyIcon,
                    contentDescription = stringResource(R.string.settings_copy_value, label),
                )
            }
            if (shareable) {
                IconButton(onClick = { context.shareText(value, label) }) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = stringResource(R.string.settings_share_value, label),
                    )
                }
            }
        }
    }
}

/** 箇条書きの一行 */
@Composable
fun Bullet(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "•",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.clearAndSetSemantics {},
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

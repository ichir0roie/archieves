package io.github.ichir0roie.archieves.ui.menu

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.TodayMenuStateRead
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.ui.AiFundingNote
import io.github.ichir0roie.archieves.ui.ErrorText
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.Route
import io.github.ichir0roie.archieves.ui.formatDateTime
import io.github.ichir0roie.archieves.ui.legalLinks
import io.github.ichir0roie.archieves.ui.openExternal
import kotlinx.coroutines.delay

/**
 * 画面に戻ったとき(初めて出たときも)に読み直し、AI が書いている間は進み具合を読み続ける。
 * 裏に回っている間は読まない(戻ったときに読み直す)
 */
@Composable
internal fun TodayMenuRefresh(
    model: TodayMenuModel,
    writing: Boolean,
) {
    LifecycleResumeEffect(model) {
        model.resume()
        onPauseOrDispose { }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(model, writing, lifecycleOwner) {
        if (!writing) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(MENU_POLL_INTERVAL_MS)
                model.poll()
            }
        }
    }
}

/** 頼めなかった・同意を送れなかったときの知らせ */
@Composable
internal fun RequestFailure(failure: LoadFailure) {
    ErrorText(stringResource(if (failure == LoadFailure.OFFLINE) R.string.load_offline else R.string.menu_request_failed))
}

/**
 * 今日のメニューの中身。今日のメニューの画面とホームで使う。
 * AI の利用に同意した人は、ボタンで API に書かせる。同意がまだなら、送る内容を見せて同意を受ける。
 * 画面から頼めない人には、本人の AI がトークン(MCP)で書く頼み方も出す
 *
 * @param requesting 頼んでいる・同意を送っている間。ボタンを押せなくする
 * @param withTitle 見出しに「今日のメニュー」も入れる(画面の題が別にあるホーム)
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TodayMenuPanel(
    state: TodayMenuStateRead,
    requesting: Boolean,
    onAsk: () -> Unit,
    onAgree: () -> Unit,
    withTitle: Boolean = false,
) {
    val locale = LocalConfiguration.current.locales[0]
    val menu = state.menu
    val writing = state.writing
    // 頼んだあとに本人の AI が書いていれば、進み具合も失敗も知らせない
    val failed = state.status == "failed" && menu == null
    val date = formatMenuDate(state.menuDate, locale)
    var consentOpen by rememberSaveable { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.Bottom,
        ) {
            Text(
                text = if (withTitle) stringResource(R.string.menu_title_with_date, date) else date,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
            if (menu != null) {
                Muted(stringResource(R.string.menu_author, menu.author, formatDateTime(menu.updatedAt, locale)))
            }
        }
        if (menu != null) TodayMenuBody(menu.body)
        if (writing && menu == null) {
            Panel(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator()
                    Text(
                        text = stringResource(R.string.menu_writing),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        if (failed) ErrorText(stringResource(R.string.menu_failed))
        if (menu == null && !writing) {
            Panel {
                if (!failed) {
                    Text(
                        text = stringResource(R.string.menu_empty),
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (state.canRequest || state.needsConsent) Muted(stringResource(R.string.menu_empty_lead))
                }
                if (state.canRequest) {
                    Button(
                        onClick = onAsk,
                        enabled = !requesting,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.menu_write)) }
                    AiFundingNote(state)
                }
                if (state.needsConsent) {
                    Text(
                        text = stringResource(R.string.menu_needs_consent),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedButton(
                        onClick = { consentOpen = true },
                        enabled = !requesting,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.menu_open_consent)) }
                    AiFundingNote(state)
                }
                if (state.limitReached) AiFundingNote(state)
                if (!state.canRequest) {
                    // ほかに書かせる方法があるときは、畳んでおく
                    HowTo(initiallyOpen = !state.needsConsent && !state.limitReached)
                }
            }
        }
    }

    // 開いている間にメニューが書かれた・ほかの端末で同意したなら、出さない
    if (consentOpen && state.needsConsent) {
        AiConsentDialog(
            onAgree = {
                consentOpen = false
                onAgree()
            },
            onDismiss = { consentOpen = false },
        )
    }
}

/** AI に頼むボタンのそばに出す、費用が何から出るか */
@Composable
private fun AiFundingNote(state: TodayMenuStateRead) {
    AiFundingNote(
        funding = state.funding,
        freeRemaining = state.freeRemaining,
        raisesToUsd = state.raisesToUsd,
        limitReached = state.limitReached,
    )
}

/** 本人の AI(トークンでつないだ Claude など)に書いてもらう頼み方。押すと開く・畳む */
@Composable
private fun HowTo(initiallyOpen: Boolean) {
    val nav = LocalNav.current
    var open by rememberSaveable(initiallyOpen) { mutableStateOf(initiallyOpen) }
    Column {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable(
                        onClickLabel = stringResource(if (open) R.string.close else R.string.menu_expand),
                        role = Role.Button,
                        onClick = { open = !open },
                    ).padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.menu_how_to_title),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
            )
        }
        AnimatedVisibility(open) {
            Column {
                Muted(stringResource(R.string.menu_how_to))
                TextButton(onClick = { nav.go(Route.Settings) }) { Text(stringResource(R.string.menu_open_settings)) }
            }
        }
    }
}

/** 記録を Anthropic に送って AI に書かせることに同意する前に、何を送るかを見せる */
@Composable
private fun AiConsentDialog(
    onAgree: () -> Unit,
    onDismiss: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    val privacyPolicy = legalLinks().privacyPolicy
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.menu_consent_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.menu_consent_sent))
                TextButton(onClick = { uriHandler.openExternal(privacyPolicy) }) {
                    Text(stringResource(R.string.legal_privacy))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onAgree) { Text(stringResource(R.string.menu_consent_agree)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** 今日のメニューの本文。見出しごとの枠に分け、練習の流れには射つ順の番号を付ける */
@Composable
fun TodayMenuBody(body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (section in parseTodayMenu(body)) {
            MenuSectionCard(section)
        }
    }
}

@Composable
private fun MenuSectionCard(section: MenuSection) {
    val scheme = MaterialTheme.colorScheme
    val isGoal = section.kind == MenuSectionKind.GOAL
    // 目標は、射つ前に先に目に入るよう、色を付けて太くする(Web の .menu-section.goal)
    val accent = if (isGoal) scheme.primary else scheme.onSurfaceVariant
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors =
            CardDefaults.cardColors(
                containerColor = if (isGoal) scheme.primary.copy(alpha = 0.09f).compositeOver(scheme.surface) else scheme.surface,
                contentColor = scheme.onSurface,
            ),
        border = if (isGoal) BorderStroke(1.dp, scheme.primary.copy(alpha = 0.45f).compositeOver(scheme.surface)) else null,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val textStyle =
                if (isGoal) {
                    MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold)
                } else {
                    MaterialTheme.typography.bodyLarge
                }
            section.heading?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelLarge,
                    color = accent,
                    modifier = Modifier.semantics { heading() },
                )
            }
            for (block in section.blocks) {
                when (block) {
                    is MenuBlock.Paragraph ->
                        Text(
                            text = block.text,
                            style = textStyle,
                        )
                    is MenuBlock.Bullets ->
                        if (section.kind == MenuSectionKind.FLOW) {
                            FlowSteps(block.items)
                        } else {
                            for (item in block.items) {
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "・",
                                        style = textStyle,
                                        color = accent,
                                    )
                                    Text(
                                        text = item,
                                        style = textStyle,
                                    )
                                }
                            }
                        }
                }
            }
        }
    }
}

/** 練習の流れ。射つ順の番号を付け、番号どうしを線でつなぐ */
@Composable
private fun FlowSteps(items: List<String>) {
    val scheme = MaterialTheme.colorScheme
    Column {
        items.forEachIndexed { index, item ->
            val (lead, detail) = splitFlowStep(item)
            val isLast = index == items.lastIndex
            Row(
                modifier = Modifier.height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier =
                            Modifier
                                .defaultMinSize(minWidth = 26.dp, minHeight = 26.dp)
                                .background(scheme.primary, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = (index + 1).toString(),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onPrimary,
                        )
                    }
                    if (!isLast) {
                        Box(
                            Modifier
                                .padding(vertical = 4.dp)
                                .width(2.dp)
                                .weight(1f)
                                .background(scheme.outlineVariant),
                        )
                    }
                }
                Column(Modifier.weight(1f).padding(bottom = if (isLast) 0.dp else 14.dp)) {
                    Text(
                        text = lead,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (detail.isNotEmpty()) {
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

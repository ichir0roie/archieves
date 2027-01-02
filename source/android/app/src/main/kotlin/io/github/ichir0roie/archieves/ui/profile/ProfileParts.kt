package io.github.ichir0roie.archieves.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.MAX_ORGANIZATION_NAME_LENGTH
import io.github.ichir0roie.archieves.api.OrganizationSummary
import io.github.ichir0roie.archieves.api.searchOrganizations
import io.github.ichir0roie.archieves.state.Attempt
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.ui.Muted
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

// 人の画面(ランキング・プロフィール・プロフィールの設定・組織)が共に使う部品

/** 書く・変える操作に失敗したときの知らせの文 */
internal val LoadFailure.saveMessage: Int
    get() =
        when (this) {
            LoadFailure.OFFLINE -> R.string.load_offline
            LoadFailure.NOT_REGISTERED -> R.string.load_not_registered
            LoadFailure.UNAVAILABLE -> R.string.load_unavailable
            LoadFailure.REJECTED, LoadFailure.SERVER -> R.string.profile_save_failed
        }

/** 名前と、あれば括弧に入れたニックネーム */
@Composable
internal fun personName(
    name: String,
    nickname: String?,
): String = if (nickname.isNullOrEmpty()) name else "$name ${stringResource(R.string.profile_nickname_value, nickname)}"

/** 打ち終わりを待つ長さ。一文字ごとに API を叩かない */
const val ORGANIZATION_SEARCH_DELAY_MS = 300L

/** 打った文字で名前が始まる組織の候補 */
class OrganizationSearch(
    private val scope: CoroutineScope,
    private val app: AppContainer,
) {
    val options = MutableStateFlow<List<OrganizationSummary>>(emptyList())
    private var job: Job? = null

    /** 空なら探さない。候補が読めなくても、名前は打てるので知らせない */
    fun search(input: String) {
        job?.cancel()
        val text = input.trim()
        if (text.isEmpty()) {
            options.value = emptyList()
            return
        }
        job =
            scope.launch {
                delay(ORGANIZATION_SEARCH_DELAY_MS)
                options.value =
                    when (val result = app.calls.attempt("組織を探せなかった") { app.api.searchOrganizations(text) }) {
                        is Attempt.Done -> result.value
                        is Attempt.Failed -> emptyList()
                    }
            }
    }

    fun clear() = search("")
}

/**
 * 組織を名前で探して選ぶ窓。名前の先頭を打つと、今ある組織が候補に並ぶ。
 *
 * @param onPick 候補を選んだ
 * @param onText 渡すと、候補に無い名前も「決定」でそのまま決められる(空も決められる)
 * @param clearLabel 渡すと、選んであるものを外すボタンを出す
 */
@Composable
internal fun OrganizationDialog(
    title: String,
    hint: String,
    initial: String,
    search: OrganizationSearch,
    onDismiss: () -> Unit,
    onPick: (OrganizationSummary) -> Unit,
    onText: ((String) -> Unit)? = null,
    clearLabel: String? = null,
    onClear: () -> Unit = {},
) {
    val name = rememberTextFieldState(initial)
    val options by search.options.collectAsStateWithLifecycle()
    LaunchedEffect(name) {
        snapshotFlow { name.text.toString() }.collect { search.search(it) }
    }
    // 閉じたあとに、前の候補を次の窓へ持ち越さない
    DisposableEffect(search) {
        onDispose { search.clear() }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    state = name,
                    label = { Text(stringResource(R.string.profile_organization_name)) },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    inputTransformation = InputTransformation.maxLengthTrim(MAX_ORGANIZATION_NAME_LENGTH),
                    modifier = Modifier.fillMaxWidth(),
                )
                Muted(hint)
                Column(Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
                    for (option in options) {
                        ListItem(onClick = { onPick(option) }) { Text(option.name) }
                    }
                }
            }
        },
        confirmButton = {
            if (onText != null) {
                TextButton(onClick = { onText(name.text.toString().trim()) }) { Text(stringResource(R.string.ok)) }
            }
        },
        dismissButton = {
            if (clearLabel != null) {
                TextButton(onClick = onClear) { Text(clearLabel) }
            }
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** 並べた中から一つを選ぶ、つながったボタン(Web の Segment) */
@Composable
internal fun <T> Segments(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    enabled: Boolean = true,
) {
    // 大きな文字で名前が折り返しても、ボタンの高さを揃える
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        options.forEachIndexed { index, (value, label) ->
            SegmentedButton(
                selected = value == selected,
                onClick = { onSelect(value) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                enabled = enabled,
                // 選んだ印を出すと、その分だけ名前の幅が狭くなって折り返す。選んだボタンは色で分かる
                icon = {},
                modifier = Modifier.fillMaxHeight(),
            ) { Text(label) }
        }
    }
}

/**
 * 押すと選択肢が下に開くボタン。選んであれば、名前と値を出す。
 *
 * @param value null なら「すべて」
 */
@Composable
internal fun <T : Any> MenuChip(
    name: String,
    options: List<Pair<T, String>>,
    value: T?,
    onChange: (T?) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }

    fun choose(next: T?) {
        open = false
        onChange(next)
    }
    val valueLabel = options.firstOrNull { it.first == value }?.second
    Box {
        FilterChip(
            selected = value != null,
            onClick = { open = true },
            label = { Text(if (valueLabel == null) name else stringResource(R.string.ranking_filter_value, name, valueLabel)) },
            trailingIcon = {
                Icon(
                    imageVector = Icons.Filled.ArrowDropDown,
                    contentDescription = null,
                    modifier = Modifier.size(FilterChipDefaults.IconSize),
                )
            },
        )
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
        ) {
            MenuOption(
                label = stringResource(R.string.ranking_all),
                chosen = value == null,
                onClick = { choose(null) },
            )
            for ((option, label) in options) {
                MenuOption(
                    label = label,
                    chosen = option == value,
                    onClick = { choose(option) },
                )
            }
        }
    }
}

@Composable
private fun MenuOption(
    label: String,
    chosen: Boolean,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(label) },
        onClick = onClick,
        trailingIcon =
            if (chosen) {
                {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                    )
                }
            } else {
                null
            },
        modifier = Modifier.semantics { selected = chosen },
    )
}

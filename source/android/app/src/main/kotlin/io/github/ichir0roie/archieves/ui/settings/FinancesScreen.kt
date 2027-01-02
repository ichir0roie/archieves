package io.github.ichir0roie.archieves.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.FinancesRead
import io.github.ichir0roie.archieves.api.MonthlyFinanceRead
import io.github.ichir0roie.archieves.api.addTip
import io.github.ichir0roie.archieves.api.finances
import io.github.ichir0roie.archieves.state.Loadable
import io.github.ichir0roie.archieves.ui.LoadStatus
import io.github.ichir0roie.archieves.ui.LocalApp
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.ScreenModel
import io.github.ichir0roie.archieves.ui.SectionTitle
import io.github.ichir0roie.archieves.ui.formatMonth
import io.github.ichir0roie.archieves.ui.formatUsd
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// おひねりの額の選択肢(ドル)。Web の TipPanel と同じ
private val TIP_AMOUNTS = listOf(1, 3, 5, 10, 20)

/**
 * @property amount 足してよいかを確かめている額(ドル)
 * @property failure 失敗の知らせの文
 */
data class TipState(
    val amount: Int? = null,
    val busy: Boolean = false,
    val failure: Int? = null,
)

/** 運営の収支と、おひねり */
class FinancesModel(
    app: AppContainer,
) : ScreenModel(app) {
    val finances = MutableStateFlow(Loadable<FinancesRead>())
    val tip = MutableStateFlow(TipState())

    init {
        load()
    }

    fun load() {
        finances.load("収支を読めなかった") { app.api.finances() }
    }

    fun chooseTip(amountUsd: Int) {
        if (!tip.value.busy) tip.value = TipState(amount = amountUsd)
    }

    fun closeTip() {
        if (!tip.value.busy) tip.value = TipState()
    }

    fun addTip() {
        val amount = tip.value.amount ?: return
        if (tip.value.busy) return
        tip.update { it.copy(busy = true, failure = null) }
        viewModelScope.launch {
            val paid =
                app.payThenWrite(
                    what = "おひねりを足せなかった",
                    pay = { payTip(amount) },
                ) { app.api.addTip(amount) }
            when (paid) {
                is Paid.Done -> {
                    // 足したあとは、読み直さずに応答で差し替える
                    finances.value = Loadable(paid.value)
                    tip.value = TipState()
                }
                Paid.Cancelled -> tip.update { it.copy(busy = false) }
                is Paid.Failed -> tip.update { it.copy(busy = false, failure = paid.message) }
            }
        }
    }
}

private fun usd(value: Double): String = formatUsd(value, digits = 2)

/** 出た額。0 は -0 にしない */
private fun cost(value: Double): String = usd(if (value == 0.0) 0.0 else -value)

/** 運営の収支。入った額と出た額を月ごとにみんなに見せ、おひねりもここで受ける */
@Composable
fun FinancesScreen() {
    val app = LocalApp.current
    val model = viewModel { FinancesModel(app) }
    val finances by model.finances.collectAsStateWithLifecycle()
    val tip by model.tip.collectAsStateWithLifecycle()
    val value = finances.value
    Page(title = stringResource(R.string.finances_title)) { padding ->
        PullToRefreshBox(
            // 初めの読み込みは LoadStatus が出す
            isRefreshing = finances.loading && value != null,
            onRefresh = model::load,
            modifier = Modifier.padding(padding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "description") { Muted(stringResource(R.string.finances_description)) }
                if (value == null || finances.failure != null) {
                    item(key = "status") {
                        LoadStatus(
                            loadable = finances,
                            onRetry = model::load,
                        )
                    }
                }
                if (value != null) {
                    if (value.months.isEmpty()) {
                        item(key = "empty") { Text(stringResource(R.string.finances_empty)) }
                    }
                    items(value.months, key = { it.month }) { MonthPanel(it) }
                    // 払っても使えるものは変わらないので、この画面にだけ置き、ほかの画面では誘わない
                    if (value.acceptsTips) {
                        item(key = "tip") {
                            TipPanel(
                                myTipUsd = value.myTipUsd,
                                onChoose = model::chooseTip,
                            )
                        }
                    }
                }
            }
        }
    }
    tip.amount?.let { amount ->
        ActionDialog(
            title = stringResource(R.string.finances_tip),
            message = stringResource(R.string.finances_tip_confirm, formatUsd(amount.toDouble())),
            confirmLabel = stringResource(R.string.finances_tip_add),
            onConfirm = model::addTip,
            onDismiss = model::closeTip,
            busy = tip.busy,
            failure = tip.failure,
        )
    }
}

@Composable
private fun MonthPanel(month: MonthlyFinanceRead) {
    Panel {
        SectionTitle(formatMonth(month.month))
        AmountRow(
            label = stringResource(R.string.finances_subscription),
            value = usd(month.subscriptionUsd),
        )
        AmountRow(
            label = stringResource(R.string.finances_tip),
            value = usd(month.tipUsd),
        )
        AmountRow(
            label = stringResource(R.string.finances_ai),
            value = cost(month.aiUsd),
        )
        AmountRow(
            label = stringResource(R.string.finances_aws),
            value = cost(month.awsUsd),
        )
        AmountRow(
            label = stringResource(R.string.finances_fee),
            value = cost(month.feeUsd),
        )
        AmountRow(
            label = stringResource(R.string.finances_maintenance),
            value = cost(month.maintenanceUsd),
        )
        HorizontalDivider()
        AmountRow(
            label = stringResource(if (month.balanceUsd < 0) R.string.finances_short else R.string.finances_left),
            value = usd(month.balanceUsd),
            strong = true,
        )
    }
}

/**
 * おひねりの枠。
 *
 * @param myTipUsd 本人が今月に足したおひねり(ドル)
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TipPanel(
    myTipUsd: Int,
    onChoose: (Int) -> Unit,
) {
    Panel {
        SectionTitle(stringResource(R.string.finances_tip))
        Text(
            text = stringResource(R.string.finances_tip_description),
            style = MaterialTheme.typography.bodySmall,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (amount in TIP_AMOUNTS) {
                OutlinedButton(onClick = { onChoose(amount) }) { Text(formatUsd(amount.toDouble())) }
            }
        }
        if (myTipUsd > 0) {
            Text(
                text = stringResource(R.string.finances_tip_this_month, formatUsd(myTipUsd.toDouble())),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

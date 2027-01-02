package io.github.ichir0roie.archieves.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.R
import io.github.ichir0roie.archieves.api.AiBillingRead
import io.github.ichir0roie.archieves.api.AiSettingRead
import io.github.ichir0roie.archieves.api.aiSetting
import io.github.ichir0roie.archieves.api.cancelAiSubscription
import io.github.ichir0roie.archieves.api.saveAiConsent
import io.github.ichir0roie.archieves.api.saveAiSubscription
import io.github.ichir0roie.archieves.billing.Billing
import io.github.ichir0roie.archieves.billing.Payment
import io.github.ichir0roie.archieves.state.Attempt
import io.github.ichir0roie.archieves.state.Loadable
import io.github.ichir0roie.archieves.ui.ErrorText
import io.github.ichir0roie.archieves.ui.LoadStatus
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.Muted
import io.github.ichir0roie.archieves.ui.Page
import io.github.ichir0roie.archieves.ui.Panel
import io.github.ichir0roie.archieves.ui.Route
import io.github.ichir0roie.archieves.ui.ScreenModel
import io.github.ichir0roie.archieves.ui.SectionTitle
import io.github.ichir0roie.archieves.ui.formatMonth
import io.github.ichir0roie.archieves.ui.formatUsd
import io.github.ichir0roie.archieves.ui.legalLinks
import io.github.ichir0roie.archieves.ui.openExternal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** サブスクを払う人。本人か、本人が管理する組織 */
enum class PlanPayer {
    USER,
    ORGANIZATION,
}

/** サブスクの窓。SAVE は申し込む・上限を変える・解約をやめる */
enum class AiPlanDialog {
    SAVE,
    CANCEL,
}

/**
 * AI の設定を書き換えている様子。
 *
 * @property failure 失敗の知らせの文
 * @property dialog 開いているサブスクの窓
 */
data class AiWriteState(
    val busy: Boolean = false,
    val failure: Int? = null,
    val dialog: AiPlanDialog? = null,
)

/** 記録を Anthropic に送って AI に書かせることへの同意と、無料の残り・サブスク */
class AiSettingsModel(
    app: AppContainer,
) : ScreenModel(app) {
    val setting = MutableStateFlow(Loadable<AiSettingRead>())
    val write = MutableStateFlow(AiWriteState())

    init {
        load()
    }

    fun load() {
        setting.load("AI の設定を読めなかった") { app.api.aiSetting() }
    }

    fun saveConsent(consented: Boolean) {
        if (!begin()) return
        viewModelScope.launch {
            when (val result = app.calls.attempt("AI への同意を保存できなかった") { app.api.saveAiConsent(consented) }) {
                is Attempt.Done -> finish(result.value)
                is Attempt.Failed -> write.update { it.copy(busy = false, failure = result.failure.writeMessage) }
            }
        }
    }

    fun open(dialog: AiPlanDialog) {
        if (!write.value.busy) write.value = AiWriteState(dialog = dialog)
    }

    fun closeDialog() {
        if (!write.value.busy) write.value = AiWriteState()
    }

    /** サブスクを申し込む・月額の上限を変える・解約をやめる */
    fun subscribe(maxUsd: Int) =
        pay(
            what = "サブスクを保存できなかった",
            pay = { subscribeAi(maxUsd) },
        ) { app.api.saveAiSubscription(maxUsd) }

    fun cancelSubscription() =
        pay(
            what = "サブスクを解約できなかった",
            pay = { cancelAiSubscription() },
        ) { app.api.cancelAiSubscription() }

    private fun pay(
        what: String,
        pay: suspend Billing.() -> Payment,
        save: suspend () -> AiSettingRead,
    ) {
        if (!begin()) return
        viewModelScope.launch {
            when (val paid = app.payThenWrite(what, pay, save)) {
                is Paid.Done -> finish(paid.value)
                // 窓は開けたままにして、選び直せるようにする
                Paid.Cancelled -> write.update { it.copy(busy = false) }
                is Paid.Failed -> write.update { it.copy(busy = false, failure = paid.message) }
            }
        }
    }

    private fun begin(): Boolean {
        if (write.value.busy) return false
        write.update { it.copy(busy = true, failure = null) }
        return true
    }

    /** 変えたあとは、読み直さずに応答で差し替える */
    private fun finish(saved: AiSettingRead) {
        setting.value = Loadable(saved)
        write.value = AiWriteState()
    }
}

/** 同意していない人には、まだ売らない。申し込んだあとで同意を取り消した人は、解約できるように出す */
private val AiSettingRead.showsPlan: Boolean
    get() {
        val sellable = consented || billing.plan != null
        val hasSomething = billing.acceptsSubscription || billing.plan != null || billing.invoices.isNotEmpty()
        return sellable && hasSomething
    }

private fun usd(value: Int): String = formatUsd(value.toDouble())

private val PlanPayer.title: Int
    get() = if (this == PlanPayer.ORGANIZATION) R.string.settings_plan_title_organization else R.string.settings_plan_title

/** AI の利用。同意する・取り消すのと、無料の残り・サブスク */
@Composable
fun AiSettingsPane(
    model: AiSettingsModel,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
) {
    val nav = LocalNav.current
    val setting by model.setting.collectAsStateWithLifecycle()
    val write by model.write.collectAsStateWithLifecycle()
    val value = setting.value
    Page(
        title = stringResource(R.string.settings_ai_title),
        onBack = onBack,
        snackbar = snackbar,
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (value == null || setting.failure != null) {
                LoadStatus(
                    loadable = setting,
                    onRetry = model::load,
                )
            }
            if (value != null) {
                ConsentPanel(
                    setting = value,
                    write = write,
                    snackbar = snackbar,
                    onSave = model::saveConsent,
                )
                if (value.showsPlan) {
                    AiPlanPanel(
                        billing = value.billing,
                        payer = PlanPayer.USER,
                        onOpen = model::open,
                        onOpenFinances = { nav.go(Route.Finances) },
                    )
                }
            }
        }
    }
    val billing = value?.billing ?: return
    AiPlanDialogs(
        billing = billing,
        payer = PlanPayer.USER,
        write = write,
        onSave = model::subscribe,
        onCancel = model::cancelSubscription,
        onDismiss = model::closeDialog,
    )
}

/** サブスクの窓(上限を選ぶ・解約を確かめる)。write.dialog が開いているものを出す */
@Composable
fun AiPlanDialogs(
    billing: AiBillingRead,
    payer: PlanPayer,
    write: AiWriteState,
    onSave: (Int) -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    when (write.dialog) {
        AiPlanDialog.SAVE ->
            PlanSaveDialog(
                billing = billing,
                payer = payer,
                write = write,
                onSave = onSave,
                onDismiss = onDismiss,
            )
        AiPlanDialog.CANCEL ->
            billing.plan?.let { plan ->
                ActionDialog(
                    title = stringResource(R.string.settings_plan_cancel),
                    message = stringResource(R.string.settings_plan_cancel_confirm, formatMonth(plan.month)),
                    confirmLabel = stringResource(R.string.settings_plan_cancel),
                    onConfirm = onCancel,
                    onDismiss = onDismiss,
                    busy = write.busy,
                    failure = write.failure,
                    destructive = true,
                )
            }
        null -> Unit
    }
}

@Composable
private fun ConsentPanel(
    setting: AiSettingRead,
    write: AiWriteState,
    snackbar: SnackbarHostState,
    onSave: (Boolean) -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val privacyPolicy = legalLinks().privacyPolicy
    val openFailed = stringResource(R.string.settings_open_failed)
    Panel {
        Muted(stringResource(R.string.settings_ai_description))
        Text(
            text = stringResource(R.string.settings_ai_sent),
            style = MaterialTheme.typography.bodySmall,
        )
        TextButton(
            onClick = {
                if (!uriHandler.openExternal(privacyPolicy)) scope.launch { snackbar.showSnackbar(openFailed) }
            },
            contentPadding = PaddingValues(0.dp),
        ) { Text(stringResource(R.string.legal_privacy) + " ↗") }
        val free =
            pluralStringResource(
                R.plurals.settings_ai_free,
                setting.freeLimit,
                setting.freeLimit,
                setting.freeRemaining,
            )
        Text(
            text =
                when {
                    setting.complimentary -> stringResource(R.string.settings_ai_complimentary)
                    setting.organizationSubscribes -> free + " " + stringResource(R.string.settings_ai_organization_pays)
                    else -> free
                },
            style = MaterialTheme.typography.bodySmall,
        )
        if (setting.consented) {
            Text(
                text = stringResource(R.string.settings_ai_consented),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        // サブスクの窓を開いている間の失敗は、窓の中で知らせる
        if (write.dialog == null) {
            write.failure?.let { ErrorText(stringResource(it)) }
        }
        if (setting.consented) {
            OutlinedButton(
                onClick = { onSave(false) },
                enabled = !write.busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.settings_ai_withdraw)) }
        } else {
            Button(
                onClick = { onSave(true) },
                enabled = !write.busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.settings_ai_consent)) }
        }
    }
}

@Composable
private fun tierLabel(maxUses: Int?): String =
    if (maxUses == null) {
        stringResource(R.string.settings_plan_tier_unlimited)
    } else {
        pluralStringResource(R.plurals.settings_plan_tier, maxUses, maxUses)
    }

/** AI のサブスクの枠。本人の設定と、組織を管理する人の画面で使う(Web の AiPlan) */
@Composable
fun AiPlanPanel(
    billing: AiBillingRead,
    payer: PlanPayer,
    onOpen: (AiPlanDialog) -> Unit,
    onOpenFinances: () -> Unit,
) {
    val plan = billing.plan
    val organization = payer == PlanPayer.ORGANIZATION
    val lowest = usd(billing.price.tiers.first().monthlyUsd)
    val highest = usd(billing.price.tiers.last().monthlyUsd)
    Panel {
        SectionTitle(stringResource(payer.title))
        if (plan == null) {
            Text(
                text =
                    stringResource(
                        if (organization) R.string.settings_plan_lead_organization else R.string.settings_plan_lead,
                        lowest,
                        highest,
                    ),
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            val maxTier = billing.price.tiers.find { it.monthlyUsd == plan.maxUsd }
            AmountRow(
                label = stringResource(R.string.settings_plan_total, formatMonth(plan.month)),
                value = usd(plan.totalUsd),
                strong = true,
            )
            if (organization) {
                AmountRow(
                    label = stringResource(R.string.settings_plan_users),
                    value = pluralStringResource(R.plurals.settings_plan_user_count, plan.userCount, plan.userCount),
                )
            }
            AmountRow(
                label = stringResource(R.string.settings_plan_uses),
                value = pluralStringResource(R.plurals.settings_plan_use_count, plan.uses, plan.uses),
            )
            AmountRow(
                label = stringResource(if (organization) R.string.settings_plan_limit_organization else R.string.settings_plan_limit),
                value =
                    if (maxTier == null) {
                        usd(plan.maxUsd)
                    } else {
                        stringResource(R.string.settings_plan_limit_with_tier, usd(plan.maxUsd), tierLabel(maxTier.maxUses))
                    },
            )
            if (plan.isEnding) {
                Text(
                    text = stringResource(R.string.settings_plan_ending, formatMonth(plan.month)),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (billing.acceptsSubscription) {
            val label =
                when {
                    plan == null -> stringResource(R.string.settings_plan_open, lowest)
                    plan.isEnding -> stringResource(R.string.settings_plan_resume)
                    else -> stringResource(R.string.settings_plan_change_limit)
                }
            if (plan == null || plan.isEnding) {
                Button(
                    onClick = { onOpen(AiPlanDialog.SAVE) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(label) }
            } else {
                OutlinedButton(
                    onClick = { onOpen(AiPlanDialog.SAVE) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(label) }
            }
        }
        if (plan != null && !plan.isEnding) {
            OutlinedButton(
                onClick = { onOpen(AiPlanDialog.CANCEL) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.settings_plan_cancel)) }
        }
        if (billing.invoices.isNotEmpty()) {
            SectionTitle(
                text = stringResource(R.string.settings_plan_invoices),
                modifier = Modifier.padding(top = 8.dp),
            )
            for (invoice in billing.invoices) {
                Column {
                    AmountRow(
                        label = formatMonth(invoice.month),
                        value = usd(invoice.totalUsd),
                    )
                    val uses = pluralStringResource(R.plurals.settings_plan_use_count, invoice.uses, invoice.uses)
                    if (organization) {
                        val users = pluralStringResource(R.plurals.settings_plan_user_count, invoice.userCount, invoice.userCount)
                        Muted(stringResource(R.string.settings_plan_invoice_organization, users, uses))
                    } else {
                        Muted(uses)
                    }
                }
            }
        }
        TextButton(
            onClick = onOpenFinances,
            contentPadding = PaddingValues(0.dp),
        ) { Text(stringResource(R.string.finances_link)) }
    }
}

/** 月額の上限を選ぶ窓。申し込む・上限を変える・解約をやめる */
@Composable
private fun PlanSaveDialog(
    billing: AiBillingRead,
    payer: PlanPayer,
    write: AiWriteState,
    onSave: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val plan = billing.plan
    val price = billing.price
    // 申し込むときは、本人が選ぶまで決めない(黙って高い上限にしない)
    var maxUsd by rememberSaveable { mutableStateOf(plan?.maxUsd) }
    val lowest = usd(price.tiers.first().monthlyUsd)
    AlertDialog(
        onDismissRequest = { if (!write.busy) onDismiss() },
        title = {
            Text(stringResource(if (plan == null) payer.title else R.string.settings_plan_change_limit))
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                write.failure?.let { ErrorText(stringResource(it)) }
                Text(
                    text =
                        stringResource(
                            if (payer == PlanPayer.ORGANIZATION) R.string.settings_plan_choose_organization else R.string.settings_plan_choose,
                        ),
                    style = MaterialTheme.typography.bodySmall,
                )
                Column(Modifier.selectableGroup()) {
                    for (tier in price.tiers) {
                        ChoiceRow(
                            label = tierLabel(tier.maxUses),
                            selected = tier.monthlyUsd == maxUsd,
                            onClick = { maxUsd = tier.monthlyUsd },
                            trailing = stringResource(R.string.settings_plan_monthly, usd(tier.monthlyUsd)),
                        )
                    }
                }
                if (payer == PlanPayer.ORGANIZATION) {
                    Bullet(pluralStringResource(R.plurals.settings_plan_organization_term_sum, price.freeUses, price.freeUses))
                    Bullet(pluralStringResource(R.plurals.settings_plan_organization_term_count, price.freeUses, price.freeUses))
                    Bullet(stringResource(R.string.settings_plan_organization_term_limit))
                    Bullet(stringResource(R.string.settings_plan_organization_term_daily, price.maxCommentsPerDay))
                    Bullet(stringResource(R.string.settings_plan_organization_term_private))
                } else {
                    Bullet(
                        pluralStringResource(
                            R.plurals.settings_plan_term_count,
                            price.freeUses,
                            price.freeUses,
                            lowest,
                        ),
                    )
                    Bullet(stringResource(R.string.settings_plan_term_raise, lowest))
                    Bullet(stringResource(R.string.settings_plan_term_limit))
                    Bullet(stringResource(R.string.settings_plan_term_daily, price.maxCommentsPerDay))
                }
                Bullet(stringResource(R.string.settings_plan_term_month))
                Bullet(stringResource(R.string.settings_plan_term_cancel))
            }
        },
        confirmButton = {
            TextButton(
                onClick = { maxUsd?.let(onSave) },
                enabled = !write.busy && maxUsd != null,
            ) {
                Text(
                    stringResource(
                        when {
                            plan == null -> R.string.settings_plan_subscribe
                            plan.isEnding -> R.string.settings_plan_resume
                            else -> R.string.save
                        },
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !write.busy,
            ) { Text(stringResource(R.string.cancel)) }
        },
    )
}

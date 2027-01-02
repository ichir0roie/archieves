package io.github.ichir0roie.archieves.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.api.AiBillingRead
import io.github.ichir0roie.archieves.api.cancelOrganizationAiSubscription
import io.github.ichir0roie.archieves.api.organizationAiBilling
import io.github.ichir0roie.archieves.api.saveOrganizationAiSubscription
import io.github.ichir0roie.archieves.billing.Billing
import io.github.ichir0roie.archieves.billing.Payment
import io.github.ichir0roie.archieves.state.Loadable
import io.github.ichir0roie.archieves.ui.LoadStatus
import io.github.ichir0roie.archieves.ui.LocalNav
import io.github.ichir0roie.archieves.ui.Route
import io.github.ichir0roie.archieves.ui.ScreenModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 組織が払う AI のサブスク。組織を管理する人と管理者にだけ読める(ほかの人には、読めても中身が null) */
class OrganizationAiPlanModel(
    app: AppContainer,
    private val organizationId: Int,
) : ScreenModel(app) {
    val billing = MutableStateFlow(Loadable<AiBillingRead?>())
    val write = MutableStateFlow(AiWriteState())

    init {
        load()
    }

    fun load() {
        billing.load("組織のサブスクを読めなかった") { app.api.organizationAiBilling(organizationId) }
    }

    fun open(dialog: AiPlanDialog) {
        if (!write.value.busy) write.value = AiWriteState(dialog = dialog)
    }

    fun closeDialog() {
        if (!write.value.busy) write.value = AiWriteState()
    }

    /** サブスクを申し込む・一人の月額の上限を変える・解約をやめる */
    fun subscribe(maxUsd: Int) =
        pay(
            what = "組織のサブスクを保存できなかった",
            pay = { subscribeAiForOrganization(organizationId, maxUsd) },
        ) { app.api.saveOrganizationAiSubscription(organizationId, maxUsd) }

    fun cancelSubscription() =
        pay(
            what = "組織のサブスクを解約できなかった",
            pay = { cancelAiForOrganization(organizationId) },
        ) { app.api.cancelOrganizationAiSubscription(organizationId) }

    private fun pay(
        what: String,
        pay: suspend Billing.() -> Payment,
        save: suspend () -> AiBillingRead,
    ) {
        if (write.value.busy) return
        write.update { it.copy(busy = true, failure = null) }
        viewModelScope.launch {
            when (val paid = app.payThenWrite(what, pay, save)) {
                is Paid.Done -> {
                    // 変えたあとは、読み直さずに応答で差し替える
                    billing.value = Loadable(paid.value)
                    write.value = AiWriteState()
                }
                // 窓は開けたままにして、選び直せるようにする
                Paid.Cancelled -> write.update { it.copy(busy = false) }
                is Paid.Failed -> write.update { it.copy(busy = false, failure = paid.message) }
            }
        }
    }
}

/** 申し込めず、今のサブスクも請求の履歴も無ければ、出すものが無い(Web の AiPlan と同じ) */
private val AiBillingRead.hasSomething: Boolean
    get() = acceptsSubscription || plan != null || invoices.isNotEmpty()

/** 組織の画面に出す、組織が払う AI のサブスクの枠。管理していない人には何も出さない */
@Composable
fun OrganizationAiPlan(model: OrganizationAiPlanModel) {
    val nav = LocalNav.current
    val billing by model.billing.collectAsStateWithLifecycle()
    val write by model.write.collectAsStateWithLifecycle()
    if (billing.failure != null) {
        LoadStatus(
            loadable = billing,
            onRetry = model::load,
        )
    }
    val value = billing.value?.takeIf { it.hasSomething } ?: return
    AiPlanPanel(
        billing = value,
        payer = PlanPayer.ORGANIZATION,
        onOpen = model::open,
        onOpenFinances = { nav.go(Route.Finances) },
    )
    AiPlanDialogs(
        billing = value,
        payer = PlanPayer.ORGANIZATION,
        write = write,
        onSave = model::subscribe,
        onCancel = model::cancelSubscription,
        onDismiss = model::closeDialog,
    )
}

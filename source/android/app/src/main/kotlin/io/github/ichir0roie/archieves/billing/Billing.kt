package io.github.ichir0roie.archieves.billing

/** 支払いの結果 */
sealed interface Payment {
    /** 支払えた(請求するものが無いときも)。API に記録してよい */
    data object Done : Payment

    /** 本人がやめた。何も変えない */
    data object Cancelled : Payment

    /** 支払えなかった。何も変えない */
    data object Failed : Payment
}

/**
 * アプリ内の支払いをつなぐ場所(枠)。額と上限は API が持ち(users/me/ai/subscription・users/me/tips)、
 * ここは、その前に端末で支払いを済ませる所。Google Play で配るアプリは、アプリ内の機能の支払いに
 * Play の課金(Play Billing Library)を使うので、つなぐときはこのインターフェースを実装して AppContainer に渡す。
 *
 * 画面は、API に書く前にここを呼び、Payment.Done のときだけ API に書く。
 */
interface Billing {
    /** おひねり(一回きりの支払い) */
    suspend fun payTip(amountUsd: Int): Payment

    /** AI のサブスクを始める・月の上限を変える */
    suspend fun subscribeAi(maxUsd: Int): Payment

    /** AI のサブスクをやめる */
    suspend fun cancelAiSubscription(): Payment

    /** 組織が払う AI のサブスクを始める・一人の月の上限を変える。払うのは、組織を管理する人 */
    suspend fun subscribeAiForOrganization(
        organizationId: Int,
        maxUsd: Int,
    ): Payment

    /** 組織が払う AI のサブスクをやめる */
    suspend fun cancelAiForOrganization(organizationId: Int): Payment
}

/**
 * 支払いをつないでいない間の実装。何も請求せずに通す。API も支払いのサービスにつないでおらず、
 * 受け付けるのは BILLING_ENABLED の環境だけ(本番は切ってある)
 */
object NoBilling : Billing {
    override suspend fun payTip(amountUsd: Int): Payment = Payment.Done

    override suspend fun subscribeAi(maxUsd: Int): Payment = Payment.Done

    override suspend fun cancelAiSubscription(): Payment = Payment.Done

    override suspend fun subscribeAiForOrganization(
        organizationId: Int,
        maxUsd: Int,
    ): Payment = Payment.Done

    override suspend fun cancelAiForOrganization(organizationId: Int): Payment = Payment.Done
}

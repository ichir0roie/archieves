package io.github.ichir0roie.archieves.api

// 運営の収支とおひねりの口

/** 運営の収支。管理者が費用を入れた月だけが並ぶ */
suspend fun ArchievesApi.finances(): FinancesRead = get("finances")

/**
 * 今月の請求におひねりを足す。
 *
 * @throws ApiException おひねりを受け付けていなければ 409
 */
suspend fun ArchievesApi.addTip(amountUsd: Int): FinancesRead = post("users/me/tips", TipWrite(amountUsd = amountUsd))

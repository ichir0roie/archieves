package io.github.ichir0roie.archieves.api

// 本人の口

/** @throws ApiException 本人の行が無ければ 404(detail は CURRENT_USER_NOT_REGISTERED) */
suspend fun ArchievesApi.me(): MeRead = get("users/me")

/** 本人の行を返す。無ければ、渡した名前で作る */
suspend fun ArchievesApi.ensureMe(user: UserCreate): MeRead = post("users/me/ensure", user)

/** エラーの集積に送る欄の最大の長さ。API の app/core/support.py の MAX_ERROR_*_LENGTH と揃える */
const val MAX_ERROR_PATH_LENGTH = 500
const val MAX_ERROR_MESSAGE_LENGTH = 1000

/** アプリで起きた API の失敗を、エラーの集積に送る。登録の前(本人の行が無い)でも受け付ける */
suspend fun ArchievesApi.sendErrorReport(report: ErrorReportCreate): Unit = post("error-reports", report)

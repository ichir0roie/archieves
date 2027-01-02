package io.github.ichir0roie.archieves.api

import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.forms.InputProvider
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.prepareGet
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.isSuccess
import io.ktor.http.quote
import io.ktor.utils.io.jvm.javaio.copyTo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.asSource
import kotlinx.io.buffered
import java.io.File

// 設定の画面の口(AI の利用・AI のトークン・記録の出し入れ・アカウントの削除)

/** API の app/core/access_token.py の MAX_NAME_LENGTH */
const val MAX_ACCESS_TOKEN_NAME_LENGTH = 50

const val IMPORT_SOURCE_MYTARGETS: ImportSource = "android_mytargets"
const val IMPORT_SOURCE_ARCHIEVES: ImportSource = "archieves"

private val EXPORT_FILE_NAME = Regex("filename=\"([^\"]+)\"")

/** AI に書かせることへの同意と、無料の残り・サブスク */
suspend fun ArchievesApi.aiSetting(): AiSettingRead = get("users/me/ai")

/** 記録と日記を Anthropic に送って AI に書かせることに、同意する・取り消す */
suspend fun ArchievesApi.saveAiConsent(consented: Boolean): AiSettingRead = put("users/me/ai", AiSettingWrite(consented = consented))

/** サブスクを申し込む・月額の上限を変える・解約を取り消す */
suspend fun ArchievesApi.saveAiSubscription(maxUsd: Int): AiSettingRead =
    put("users/me/ai/subscription", AiSubscriptionWrite(maxUsd = maxUsd))

/** サブスクを解約する。その月の終わりまでは使える */
suspend fun ArchievesApi.cancelAiSubscription(): AiSettingRead = send(HttpMethod.Delete, "users/me/ai/subscription").body()

/** 本人が発行したトークン。期限の切れたものも含む。新しい順 */
suspend fun ArchievesApi.accessTokens(): List<AccessTokenRead> = get("access-tokens")

/**
 * トークンを発行する。平文(token)は、この応答にしか載らない。
 *
 * @throws ApiException 発行できる数を越えていれば 409
 */
suspend fun ArchievesApi.createAccessToken(
    name: String,
    expiresInDays: Int,
): AccessTokenCreated = post("access-tokens", AccessTokenCreate(name = name, expiresInDays = expiresInDays))

/** トークンを失効させる */
suspend fun ArchievesApi.deleteAccessToken(id: Int) = delete("access-tokens/$id")

/**
 * 本人の記録の SQLite のファイルを into に書く。大きくなりうるので、メモリに溜めずに流す。
 *
 * @return API が付けたファイル名
 * @throws ApiException 失敗の応答
 */
suspend fun ArchievesApi.exportRecords(into: File): String {
    val token = idToken()
    return client.prepareGet("$siteUrl/api/v1/export/records.db") { bearerAuth(token) }.execute { response ->
        if (!response.status.isSuccess()) throw ApiException(response.status.value)
        withContext(Dispatchers.IO) {
            into.outputStream().use { response.bodyAsChannel().copyTo(it) }
        }
        EXPORT_FILE_NAME.find(response.headers[HttpHeaders.ContentDisposition].orEmpty())?.groupValues?.get(1) ?: "records.db"
    }
}

/**
 * ほかのアプリ・このアプリのエクスポートのファイルを、本人の記録として取り込む。
 *
 * @param fileName 本人が選んだファイルの名前。API は拡張子で、source のファイルかを確かめる
 * @throws ApiException 取り込めないファイルなら 400
 */
suspend fun ArchievesApi.importRecords(
    source: ImportSource,
    fileName: String,
    file: File,
): ImportResult =
    send(HttpMethod.Post, "import") {
        setBody(
            MultiPartFormDataContent(
                formData {
                    append("source", source)
                    append(
                        key = "file",
                        value = InputProvider(file.length()) { file.inputStream().asSource().buffered() },
                        headers = Headers.build { append(HttpHeaders.ContentDisposition, "filename=${fileName.quote()}") },
                    )
                },
            ),
        )
    }.body()

/** 本人のアカウントと記録をすべて消す。ログインの利用者(Cognito)は、このあとアプリが消す */
suspend fun ArchievesApi.deleteMe() = delete("users/me")

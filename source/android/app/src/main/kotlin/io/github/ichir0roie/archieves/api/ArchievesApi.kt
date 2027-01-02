package io.github.ichir0roie.archieves.api

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.parameter
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * API が失敗の応答を返した。
 *
 * @property detail API が付けた理由(FastAPI の detail)。文でなければ JSON のまま
 * @property method 失敗した要求のメソッド
 * @property path 失敗した要求のパス(/api/v1/ から)
 */
class ApiException(
    val status: Int,
    val detail: String? = null,
    val method: String? = null,
    val path: String? = null,
) : Exception("API が $status を返した${detail?.let { ": $it" }.orEmpty()}")

/** API の app/core/errors.py の CURRENT_USER_NOT_REGISTERED。本人の行が無い(登録の前)ときの 404 に付く */
const val CURRENT_USER_NOT_REGISTERED = "Current user not registered"

/**
 * API の口。ここには送り方だけを置き、口ごとの関数は同じパッケージの別のファイルに拡張関数で書く。
 *
 * @param siteUrl 画面のサイト(route handler が API へ流す)か、local ではテスト用の API
 * @param idToken 要求ごとに呼ぶ。期限の切れたものを使い回さない
 */
class ArchievesApi(
    engine: HttpClientEngine,
    val siteUrl: String,
    @PublishedApi internal val idToken: suspend () -> String,
) {
    @PublishedApi
    internal val json =
        Json {
            // 後から足された欄を、古いアプリが読み飛ばせるようにする
            ignoreUnknownKeys = true
            // 送る記録は、null の欄も省かずに送る(API は、送られた欄だけを書く)
            encodeDefaults = true
        }

    @PublishedApi
    internal val client =
        HttpClient(engine) {
            install(ContentNegotiation) { json(json) }
            install(HttpTimeout) {
                // 冷えた API(Lambda)は返るまで数秒かかる
                requestTimeoutMillis = 30_000
            }
        }

    /**
     * @param query 値が null の項目は付けない。値が並びなら、同じ名前で一つずつ付ける
     * @throws ApiException 失敗の応答
     */
    @PublishedApi
    internal suspend fun send(
        method: HttpMethod,
        path: String,
        query: Array<out Pair<String, Any?>> = emptyArray(),
        configure: HttpRequestBuilder.() -> Unit = {},
    ): HttpResponse {
        val token = idToken()
        val response =
            client.request("$siteUrl/api/v1/$path") {
                this.method = method
                bearerAuth(token)
                for ((name, value) in query) {
                    when (value) {
                        null -> Unit
                        is Iterable<*> -> value.forEach { parameter(name, it) }
                        else -> parameter(name, value)
                    }
                }
                configure()
            }
        if (!response.status.isSuccess()) {
            throw ApiException(response.status.value, detailOf(response), method.value, "/api/v1/$path")
        }
        return response
    }

    private suspend fun detailOf(response: HttpResponse): String? =
        try {
            when (val detail = (json.parseToJsonElement(response.bodyAsText()) as? JsonObject)?.get("detail")) {
                null -> null
                is JsonPrimitive -> detail.content
                else -> detail.toString()
            }
        } catch (_: SerializationException) {
            // JSON でない応答(途中の中継が返したものなど)
            null
        }

    suspend inline fun <reified T> get(
        path: String,
        vararg query: Pair<String, Any?>,
    ): T = send(HttpMethod.Get, path, query).read()

    suspend inline fun <reified B, reified T> post(
        path: String,
        body: B,
    ): T = send(HttpMethod.Post, path) { jsonBody(body) }.read()

    /** 中身の無い POST */
    suspend inline fun <reified T> post(path: String): T = send(HttpMethod.Post, path).read()

    suspend inline fun <reified B, reified T> put(
        path: String,
        body: B,
    ): T = send(HttpMethod.Put, path) { jsonBody(body) }.read()

    suspend inline fun <reified B, reified T> patch(
        path: String,
        body: B,
    ): T = send(HttpMethod.Patch, path) { jsonBody(body) }.read()

    suspend fun delete(path: String) {
        send(HttpMethod.Delete, path)
    }

    @PublishedApi
    internal inline fun <reified B> HttpRequestBuilder.jsonBody(body: B) {
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    /** 中身の無い応答(204)は、Unit で受ける */
    @PublishedApi
    internal suspend inline fun <reified T> HttpResponse.read(): T = if (T::class == Unit::class) Unit as T else body()
}

package io.github.ichir0roie.archieves.api

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

/** API が失敗の応答を返した */
class ApiException(
    val status: Int,
) : Exception("API が $status を返した")

/**
 * @param siteUrl 画面のサイト(route handler が API へ流す)か、local ではテスト用の API
 * @param idToken 要求ごとに呼ぶ。期限の切れたものを使い回さない
 */
class ArchievesApi(
    engine: HttpClientEngine,
    private val siteUrl: String,
    private val idToken: suspend () -> String,
) {
    private val client =
        HttpClient(engine) {
            install(ContentNegotiation) {
                // 後から足された欄を、古いアプリが読み飛ばせるようにする
                json(Json { ignoreUnknownKeys = true })
            }
            install(HttpTimeout) {
                // 冷えた API(Lambda)は返るまで数秒かかる
                requestTimeoutMillis = 30_000
            }
        }

    suspend fun gameYears(): List<Int> = get("games/years")

    // API の既定の 100 件で切れないよう、Web と同じく上限を広げる
    suspend fun gamesOfYear(year: Int): List<GameRead> = get("games", "year" to year, "limit" to 10_000)

    suspend fun gameScoresOfYear(year: Int): List<GameScoreSummary> = get("games/scores", "year" to year)

    suspend fun gameSheet(gameId: Int): GameSheetRead = get("games/$gameId/sheet")

    private suspend inline fun <reified T> get(
        path: String,
        vararg query: Pair<String, Any>,
    ): T {
        val token = idToken()
        val response =
            client.get("$siteUrl/api/v1/$path") {
                bearerAuth(token)
                query.forEach { (name, value) -> parameter(name, value) }
            }
        if (!response.status.isSuccess()) throw ApiException(response.status.value)
        return response.body()
    }
}

package io.github.ichir0roie.archieves.api

import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.content.OutgoingContent
import io.ktor.http.isSuccess
import io.ktor.util.cio.readChannel
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

// 写真モードの写真の口。Web の source/front/src/lib/api/client.ts の写真の関数と揃える

private val ABSOLUTE_URL = Regex("^https?://")

/** 写真を送る・読むときに待つ長さ。元の写真は数十 MB あることがあり、ふつうの要求の上限(30 秒)では足りない */
private const val PHOTO_FILE_TIMEOUT_MS = 5 * 60_000L

/**
 * エンドの写真を受け付けてもらい、元の写真と表示の画像を送る先を受け取る。撮り直しなら前の写真と置き換わる。
 * 送る先(S3 の署名付き URL)は、渡した大きさと同じ大きさの本文だけを通す。
 * エンドがゴミ箱の中なら 404、消えて戻らないなら 410
 */
suspend fun ArchievesApi.startPhotoUpload(
    endId: Int,
    contentType: String,
    contentLength: Int,
    displayContentLength: Int,
): PhotoUploadRead = post("ends/$endId/photo", PhotoUploadCreate(contentType, contentLength, displayContentLength))

/** 表示の画像を作り直して送る先を受け取る(手で的を合わせ直したときなど) */
suspend fun ArchievesApi.startDisplayUpload(
    photoId: Int,
    contentLength: Int,
): DisplayUploadRead = post("photos/$photoId/display", DisplayUploadCreate(contentLength))

/**
 * 端末で処理した結果を書いてもらう。元の写真と表示の画像は先に送っておく。
 * 409 は送り終える前に書いたもので、送り直してから書き直す
 */
suspend fun ArchievesApi.savePhotoAnalysis(
    photoId: Int,
    analysis: PhotoAnalysisWrite,
): EndPhotoRead = put("photos/$photoId/analysis", analysis)

/** ゲームのエンドの写真を、ラウンド・エンドの順に */
suspend fun ArchievesApi.gamePhotos(gameId: Int): List<EndPhotoRead> = get("games/$gameId/photos")

/**
 * 写真の置き場への要求。url が http で始まれば S3 の署名付き URL で、ログインを付けずに直に送る
 * (署名とログインの両方を付けると S3 が断る)。そうでなければ API の道(/api/v1 からの相対)で、ログインを付ける
 *
 * @throws ApiException 失敗の応答
 */
private suspend fun <T> ArchievesApi.photoFile(
    method: HttpMethod,
    url: String,
    configure: HttpRequestBuilder.() -> Unit = {},
    read: suspend (HttpResponse) -> T,
): T {
    val absolute = ABSOLUTE_URL.containsMatchIn(url)
    val token = if (absolute) null else idToken()
    return client
        .prepareRequest(if (absolute) url else "$siteUrl/api/v1/${url.removePrefix("/")}") {
            this.method = method
            token?.let { bearerAuth(it) }
            timeout { requestTimeoutMillis = PHOTO_FILE_TIMEOUT_MS }
            configure()
        }.execute { response ->
            if (!response.status.isSuccess()) throw ApiException(response.status.value)
            read(response)
        }
}

/** 本文をファイルから少しずつ読んで送る(元の写真をメモリに載せない) */
private class FileBody(
    private val file: File,
    override val contentType: ContentType?,
) : OutgoingContent.ReadChannelContent() {
    // S3 の署名付き URL は、受け付けで渡した大きさと同じ Content-Length の本文だけを通す
    override val contentLength: Long = file.length()

    override fun readFrom(): ByteReadChannel = file.readChannel()
}

/** @param headers 受け付けが返した、付けるヘッダー(Content-Type) */
private suspend fun ArchievesApi.uploadPhoto(
    url: String,
    headers: Map<String, String>,
    body: (ContentType?) -> OutgoingContent,
) {
    // Content-Type は本文の形式として渡す(Ktor はヘッダーに直に書かせない)
    val contentType = headers.entries.firstOrNull { it.key.equals(HttpHeaders.ContentType, ignoreCase = true) }?.value
    photoFile(
        method = HttpMethod.Put,
        url = url,
        configure = {
            for ((name, value) in headers) {
                if (!name.equals(HttpHeaders.ContentType, ignoreCase = true)) header(name, value)
            }
            setBody(body(contentType?.let(ContentType::parse)))
        },
    ) {}
}

/**
 * 元の写真・表示の画像を置き場へ送る。
 *
 * @param headers 受け付けが返した、付けるヘッダー(Content-Type)
 */
suspend fun ArchievesApi.uploadPhotoFile(
    url: String,
    headers: Map<String, String>,
    file: File,
) = uploadPhoto(url, headers) { FileBody(file, it) }

/** 作り直した表示の画像を、メモリから置き場へ送る */
suspend fun ArchievesApi.uploadPhotoBytes(
    url: String,
    headers: Map<String, String>,
    bytes: ByteArray,
) = uploadPhoto(url, headers) { ByteArrayContent(bytes, it) }

/** 置き場の画像(表示の画像)を読む */
suspend fun ArchievesApi.downloadPhotoBytes(url: String): ByteArray = photoFile(HttpMethod.Get, url) { it.bodyAsBytes() }

/** 置き場の元の写真を、メモリに載せずにファイルへ読む(手で的を合わせ直すときに、元の写真を処理し直す) */
suspend fun ArchievesApi.downloadPhotoFile(
    url: String,
    to: File,
) {
    photoFile(HttpMethod.Get, url) { response ->
        val channel = response.bodyAsChannel()
        withContext(Dispatchers.IO) {
            to.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = channel.readAvailable(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                }
            }
        }
    }
}

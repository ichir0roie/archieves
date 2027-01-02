package io.github.ichir0roie.archieves.state

import android.util.Log
import io.github.ichir0roie.archieves.api.ApiException
import io.github.ichir0roie.archieves.api.CURRENT_USER_NOT_REGISTERED
import io.github.ichir0roie.archieves.auth.SignInRequiredException
import io.ktor.client.call.NoTransformationFoundException
import io.ktor.serialization.ContentConvertException
import kotlinx.coroutines.CancellationException
import java.io.IOException

private const val TAG = "Calls"

enum class LoadFailure {
    /** 圏外・時間切れ */
    OFFLINE,

    /** ログインはできたが、API に本人の行が無い */
    NOT_REGISTERED,

    /** 入れたものを API が受け付けなかった(409・422) */
    REJECTED,

    /** 見る権限が無い・もう無い(403・404) */
    UNAVAILABLE,
    SERVER,
}

/** 読み込むもの。読み直している間と失敗したときも、前に読んだ value は出したままにする */
data class Loadable<out T>(
    val value: T? = null,
    val loading: Boolean = false,
    val failure: LoadFailure? = null,
)

sealed interface Attempt<out T> {
    data class Done<T>(
        val value: T,
    ) : Attempt<T>

    /**
     * @property status API の応答のステータス。通信できなかったときは null
     * @property detail API が付けた理由
     */
    data class Failed(
        val failure: LoadFailure,
        val status: Int? = null,
        val detail: String? = null,
    ) : Attempt<Nothing>
}

/**
 * API の呼び出しの失敗を、画面で扱う形にする。ログインの切れは onExpired に知らせる(サインインへ戻す)。
 *
 * @param onUnregistered API に本人の行が無かった(登録の前か、ほかの端末でアカウントを消した)。登録の画面へ送る
 * @param onError API が返した失敗を、エラーの集積に送る。ログインの切れ・登録の前・呼ぶ側が受けて扱う失敗は渡さない
 */
class Calls(
    private val onExpired: () -> Unit,
    private val onUnregistered: () -> Unit = {},
    private val onError: (what: String, error: ApiException) -> Unit = { _, _ -> },
) {
    /** @param what ログに残す、何をしようとしたか */
    suspend fun <T> attempt(
        what: String,
        call: suspend () -> T,
    ): Attempt<T> = attempt(what, emptySet(), call)

    /**
     * @param what ログに残す、何をしようとしたか
     * @param expected 呼ぶ側が受けて扱うステータス(ほかで変わっていた 409 など)。エラーの集積に送らない
     */
    suspend fun <T> attempt(
        what: String,
        expected: Set<Int>,
        call: suspend () -> T,
    ): Attempt<T> =
        try {
            Attempt.Done(call())
        } catch (e: CancellationException) {
            throw e
        } catch (e: SignInRequiredException) {
            Log.w(TAG, "$what: ログインが切れた", e)
            onExpired()
            Attempt.Failed(LoadFailure.OFFLINE)
        } catch (e: ApiException) {
            Log.w(TAG, what, e)
            val failure =
                when {
                    e.status == 401 -> {
                        onExpired()
                        LoadFailure.OFFLINE
                    }
                    e.status == 404 && e.detail == CURRENT_USER_NOT_REGISTERED -> {
                        onUnregistered()
                        LoadFailure.NOT_REGISTERED
                    }
                    e.status in expected -> failureOf(e.status)
                    else -> {
                        onError(what, e)
                        failureOf(e.status)
                    }
                }
            Attempt.Failed(failure, e.status, e.detail)
        } catch (e: IOException) {
            Log.w(TAG, what, e)
            Attempt.Failed(LoadFailure.OFFLINE)
        } catch (e: ContentConvertException) {
            // 応答が決めた形でない(途中の中継が返した HTML など)。アプリを落とさず、サーバーの失敗として扱う
            Log.w(TAG, what, e)
            Attempt.Failed(LoadFailure.SERVER)
        } catch (e: NoTransformationFoundException) {
            Log.w(TAG, what, e)
            Attempt.Failed(LoadFailure.SERVER)
        }

    private fun failureOf(status: Int): LoadFailure =
        when (status) {
            403, 404 -> LoadFailure.UNAVAILABLE
            409, 422 -> LoadFailure.REJECTED
            else -> LoadFailure.SERVER
        }
}

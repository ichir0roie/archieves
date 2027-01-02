package io.github.ichir0roie.archieves.auth

/** ログイン。画面と API の呼び出しはここだけを使い、Cognito のことは知らない */
interface Auth {
    /** 端末にログインが残っているか。圏外でも答える */
    suspend fun isSignedIn(): Boolean

    suspend fun signIn(
        email: String,
        password: String,
    ): SignInResult

    /** 認証アプリのコード(二段階認証)を渡す */
    suspend fun confirmCode(code: String): SignInResult

    suspend fun signOut()

    /**
     * API に渡す ID トークン。期限が近ければ取り直す。
     *
     * @throws SignInRequiredException ログインしていない・期限が切れて取り直せない
     */
    suspend fun idToken(): String
}

class SignInRequiredException(
    cause: Throwable? = null,
) : Exception("ログインが要る", cause)

sealed interface SignInResult {
    data object Done : SignInResult

    data object CodeRequired : SignInResult

    data class Failed(
        val reason: SignInFailure,
    ) : SignInResult
}

enum class SignInFailure {
    BAD_CREDENTIALS,
    BAD_CODE,

    /** コードを入れるまでに時間が経ち、パスワードからやり直す */
    CODE_SESSION_EXPIRED,

    /** メールの確認・パスワードの作り直しなど、Web でする手続きが残っている */
    FINISH_ON_WEB,
    UNAVAILABLE,
}

package io.github.ichir0roie.archieves.auth

/** ログイン。画面と API の呼び出しはここだけを使い、Cognito のことは知らない */
interface Auth {
    /** 端末にログインが残っているか。圏外でも答える */
    suspend fun isSignedIn(): Boolean

    /** ログインしている利用者。ログインしていなければ null。圏外でも答える */
    suspend fun account(): Account?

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

    /** 認証アプリの二段階認証の設定。二段階認証の無いログイン(local のモック)では null */
    val twoFactor: TwoFactor?

    /** アカウントの作成と、パスワードの作り直し。ログインの相手がいないとき(local のモック)は null */
    val accounts: Accounts?

    /**
     * ログインの利用者を消す(端末のログインも消える)。API の本人の行と記録は、先に消しておく
     *
     * @return 消せたか
     */
    suspend fun deleteUser(): Boolean
}

/** 認証アプリ(TOTP)の二段階認証の設定。サインインのときにコードを渡すのは Auth.confirmCode */
interface TwoFactor {
    /** 有効か。読めなければ null */
    suspend fun isEnabled(): Boolean?

    /** 設定を始める。始められなければ null */
    suspend fun startSetup(): TwoFactorSetup?

    /** 認証アプリのコードを確かめて、有効にする */
    suspend fun enable(code: String): TwoFactorResult

    /** @return 無効にできたか */
    suspend fun disable(): Boolean
}

/** アカウントの作成と、パスワードの作り直し。どちらも、メールに届くコードで本人を確かめる */
interface Accounts {
    /** アカウントを作り、確認のコードをメールへ送る */
    suspend fun create(
        email: String,
        password: String,
    ): AccountResult

    /** メールに届いたコードで、作ったアカウントを確かめる */
    suspend fun confirm(
        email: String,
        code: String,
    ): AccountResult

    /** 確認のコードを送り直す */
    suspend fun resendCode(email: String): AccountResult

    /** パスワードを作り直すためのコードを、メールへ送る */
    suspend fun requestReset(email: String): AccountResult

    /** メールに届いたコードで、パスワードを作り直す */
    suspend fun reset(
        email: String,
        code: String,
        newPassword: String,
    ): AccountResult
}

/** 利用者の集まり(Cognito の user pool。amplify/backend.ts)が求めるパスワードの長さ。文字の種類は求めない */
const val MIN_PASSWORD_LENGTH = 12

enum class AccountResult {
    DONE,

    /** そのメールアドレスのアカウントがもうある */
    EMAIL_TAKEN,
    BAD_EMAIL,
    BAD_PASSWORD,
    BAD_CODE,
    CODE_EXPIRED,

    /** 短い間に繰り返しすぎた */
    TOO_MANY,
    FAILED,
}

/**
 * @property secret 認証アプリに入れるキー
 * @property uri 認証アプリが開く otpauth:// の URI
 */
data class TwoFactorSetup(
    val secret: String,
    val uri: String,
)

enum class TwoFactorResult {
    DONE,
    WRONG_CODE,
    FAILED,
}

/**
 * @property userId Cognito の sub。端末に置く記録を人ごとに分ける
 * @property email ログインに使ったメールアドレス。分からなければ空
 */
data class Account(
    val userId: String,
    val email: String,
)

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

    /** アカウントを作ったあと、メールに届いたコードをまだ入れていない */
    NOT_CONFIRMED,

    /** 管理者がパスワードを無効にした。作り直してから入る */
    RESET_REQUIRED,

    /** 仮のパスワードの変更など、アプリに無い手続きが残っている */
    FINISH_ON_WEB,
    UNAVAILABLE,
}

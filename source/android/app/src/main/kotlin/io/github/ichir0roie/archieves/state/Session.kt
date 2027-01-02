package io.github.ichir0roie.archieves.state

import android.util.Log
import io.github.ichir0roie.archieves.BuildConfig
import io.github.ichir0roie.archieves.api.ApiException
import io.github.ichir0roie.archieves.api.ArchievesApi
import io.github.ichir0roie.archieves.api.ErrorReportCreate
import io.github.ichir0roie.archieves.api.MAX_ERROR_MESSAGE_LENGTH
import io.github.ichir0roie.archieves.api.MAX_ERROR_PATH_LENGTH
import io.github.ichir0roie.archieves.api.MeRead
import io.github.ichir0roie.archieves.api.me
import io.github.ichir0roie.archieves.api.sendErrorReport
import io.github.ichir0roie.archieves.auth.Account
import io.github.ichir0roie.archieves.auth.AccountResult
import io.github.ichir0roie.archieves.auth.Auth
import io.github.ichir0roie.archieves.auth.SignInFailure
import io.github.ichir0roie.archieves.auth.SignInResult
import io.github.ichir0roie.archieves.data.LocalStore
import io.github.ichir0roie.archieves.data.storeKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** サインインの画面の段 */
enum class SignInStep {
    SIGN_IN,

    /** 認証アプリのコード(二段階認証) */
    CODE,

    /** アカウントを作る */
    CREATE,

    /** 作ったアカウントを、メールに届いたコードで確かめる */
    CONFIRM,

    /** パスワードを作り直すコードを、メールへ送ってもらう */
    RESET_REQUEST,

    /** メールに届いたコードと、新しいパスワードを入れる */
    RESET,
}

/**
 * @property email コードを送った先(CONFIRM・RESET の段)
 * @property codeResent コードを送り直した
 */
data class SignInState(
    val step: SignInStep = SignInStep.SIGN_IN,
    val email: String = "",
    val busy: Boolean = false,
    val failure: SignInFailure? = null,
    val accountFailure: AccountResult? = null,
    val codeResent: Boolean = false,
    /** 使っている途中でログインが切れて、ここに戻った */
    val expired: Boolean = false,
)

/** API の本人の行のうち、端末に覚えておく分。圏外でも名前と管理者かどうかが分かる */
@Serializable
data class Me(
    val id: Int,
    val name: String,
    val isAdmin: Boolean,
)

private val ME = storeKey<Me?>("me") { null }

private const val TAG = "Session"

sealed interface SessionState {
    /** 端末のログインを確かめている */
    data object Starting : SessionState

    data class SignedOut(
        val signIn: SignInState = SignInState(),
    ) : SessionState

    /**
     * @property me API の本人の行。まだ読めていなければ null(圏外で初めて開いたとき)
     * @property unregistered API に本人の行が無い。プロフィールの登録へ送る
     */
    data class SignedIn(
        val account: Account,
        val me: Me? = null,
        val unregistered: Boolean = false,
    ) : SessionState
}

/** ログインの状態。アプリに一つ */
class Session(
    private val auth: Auth,
    private val api: ArchievesApi,
    private val store: LocalStore,
    private val scope: CoroutineScope,
) {
    private val mutableState = MutableStateFlow<SessionState>(SessionState.Starting)
    val state: StateFlow<SessionState> = mutableState.asStateFlow()

    val calls =
        Calls(
            onExpired = ::expire,
            onUnregistered = ::unregister,
            onError = ::report,
        )

    init {
        scope.launch {
            if (auth.isSignedIn()) enter() else mutableState.value = SessionState.SignedOut()
        }
    }

    /** アカウントの作成・パスワードの作り直しができるか(ログインの相手がいる) */
    val canManageAccounts: Boolean get() = auth.accounts != null

    // 確認・作り直しが済んだら、続けてサインインするためのパスワード。その流れの間だけ持ち、端末には置かない
    private var pendingPassword: String? = null

    fun signIn(
        email: String,
        password: String,
    ) = submit { finish(auth.signIn(email.trim(), password), it, email.trim(), password) }

    fun confirmCode(code: String) = submit { finish(auth.confirmCode(code), it) }

    /** サインイン・アカウントの作成・パスワードの作り直しの入口を行き来する */
    fun goTo(step: SignInStep) {
        val current = (mutableState.value as? SessionState.SignedOut)?.signIn ?: return
        if (current.busy) return
        pendingPassword = null
        mutableState.value = SessionState.SignedOut(SignInState(step = step))
    }

    fun createAccount(
        email: String,
        password: String,
    ) = submit { current ->
        val address = email.trim()
        when (val result = auth.accounts?.create(address, password) ?: AccountResult.FAILED) {
            AccountResult.DONE -> {
                pendingPassword = password
                put(SignInState(step = SignInStep.CONFIRM, email = address))
            }
            else -> put(current.copy(accountFailure = result))
        }
    }

    /** メールに届いたコードでアカウントを確かめ、続けてサインインする */
    fun confirmAccount(code: String) =
        submit { current ->
            when (val result = auth.accounts?.confirm(current.email, code) ?: AccountResult.FAILED) {
                AccountResult.DONE -> signInWithPending(current.email)
                else -> put(current.copy(accountFailure = result))
            }
        }

    /** 確認のコード(CONFIRM)・作り直しのコード(RESET)を送り直す */
    fun resendCode() =
        submit { current ->
            val accounts = auth.accounts
            val result =
                when {
                    accounts == null -> AccountResult.FAILED
                    current.step == SignInStep.RESET -> accounts.requestReset(current.email)
                    else -> accounts.resendCode(current.email)
                }
            put(current.copy(codeResent = result == AccountResult.DONE, accountFailure = result.takeIf { it != AccountResult.DONE }))
        }

    fun requestReset(email: String) =
        submit { current ->
            val address = email.trim()
            when (val result = auth.accounts?.requestReset(address) ?: AccountResult.FAILED) {
                AccountResult.DONE -> put(SignInState(step = SignInStep.RESET, email = address))
                else -> put(current.copy(accountFailure = result))
            }
        }

    /** メールに届いたコードでパスワードを作り直し、続けてサインインする */
    fun resetPassword(
        code: String,
        password: String,
    ) = submit { current ->
        when (val result = auth.accounts?.reset(current.email, code, password) ?: AccountResult.FAILED) {
            AccountResult.DONE -> {
                pendingPassword = password
                signInWithPending(current.email)
            }
            else -> put(current.copy(accountFailure = result))
        }
    }

    /** 端末に置いた入力の途中のゲームは残り、同じ人が入り直すと続きから入れられる */
    fun signOut() {
        mutableState.value = SessionState.SignedOut()
        scope.launch { auth.signOut() }
    }

    /** 使っている途中でログインが切れた */
    fun expire() {
        mutableState.update { if (it is SessionState.SignedIn) SessionState.SignedOut(SignInState(expired = true)) else it }
    }

    private fun unregister() {
        mutableState.update { if (it is SessionState.SignedIn) it.copy(unregistered = true) else it }
    }

    /** API から本人の行を読み直す(名前を変えたあとなど) */
    fun refreshMe() {
        scope.launch { loadMe() }
    }

    /** 分かった本人の行を当てる */
    suspend fun setMe(user: MeRead) {
        val signedIn = mutableState.value as? SessionState.SignedIn ?: return
        val me = Me(user.id, user.name, user.isAdmin)
        store.save(signedIn.account.userId, ME, me)
        mutableState.update { if (it is SessionState.SignedIn) it.copy(me = me, unregistered = false) else it }
    }

    /**
     * API の失敗を、エラーの集積に送る(Web の lib/api/client.ts の sendErrorReport に当たる)。
     * 送れなくても何もしない。送る処理の失敗をまた送らないよう、calls を通さない
     */
    private fun report(
        what: String,
        error: ApiException,
    ) {
        val body =
            ErrorReportCreate(
                kind = "api",
                statusCode = error.status,
                // Web は開いていた画面のパスを入れる。アプリは、どのバージョンの何の処理かを入れる
                pagePath = "android/${BuildConfig.VERSION_NAME}".take(MAX_ERROR_PATH_LENGTH),
                method = error.method,
                apiPath = error.path?.take(MAX_ERROR_PATH_LENGTH),
                message = listOfNotNull(what, error.detail).joinToString(": ").take(MAX_ERROR_MESSAGE_LENGTH),
            )
        scope.launch {
            try {
                api.sendErrorReport(body)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "エラーを集積に送れなかった", e)
            }
        }
    }

    private suspend fun enter() {
        val account = auth.account()
        if (account == null) {
            mutableState.value = SessionState.SignedOut()
            return
        }
        mutableState.value = SessionState.SignedIn(account, store.load(account.userId, ME))
        loadMe()
    }

    private suspend fun loadMe() {
        // 行が無かったとき(登録の前)は、calls が unregister を呼ぶ
        val result = calls.attempt("本人の行を読めなかった") { api.me() }
        if (result is Attempt.Done) setMe(result.value)
    }

    /**
     * サインインの画面の操作を一つ流す。流している間は busy にし、重ねて受けない
     *
     * @param work 始めたときの状態(前の知らせは消してある)を受け、済んだら次の状態を put する
     */
    private fun submit(work: suspend (SignInState) -> Unit) {
        val current = (mutableState.value as? SessionState.SignedOut)?.signIn ?: return
        if (current.busy) return
        val cleared = current.copy(failure = null, accountFailure = null, codeResent = false)
        mutableState.value = SessionState.SignedOut(cleared.copy(busy = true))
        scope.launch { work(cleared) }
    }

    private fun put(signIn: SignInState) {
        mutableState.update { if (it is SessionState.SignedOut) SessionState.SignedOut(signIn) else it }
    }

    private suspend fun signInWithPending(email: String) {
        val password = pendingPassword
        if (password == null) {
            put(SignInState())
        } else {
            finish(auth.signIn(email, password), SignInState(), email, password)
        }
    }

    /**
     * サインインの結果で、次の画面を決める
     *
     * @param email 入れたメールアドレスとパスワード。確認・作り直しへ回すときに使う。コードの段では null
     */
    private suspend fun finish(
        result: SignInResult,
        current: SignInState,
        email: String? = null,
        password: String? = null,
    ) {
        val accounts = auth.accounts
        val reason = (result as? SignInResult.Failed)?.reason
        when {
            result == SignInResult.Done -> {
                pendingPassword = null
                enter()
            }
            result == SignInResult.CodeRequired -> put(SignInState(step = SignInStep.CODE))
            reason == SignInFailure.NOT_CONFIRMED && accounts != null && email != null -> {
                // 作ったまま確認していないアカウント。コードを送り直して、確認から続ける
                pendingPassword = password
                val sent = accounts.resendCode(email)
                put(SignInState(step = SignInStep.CONFIRM, email = email, accountFailure = sent.takeIf { it != AccountResult.DONE }))
            }
            reason == SignInFailure.RESET_REQUIRED && accounts != null && email != null -> {
                val sent = accounts.requestReset(email)
                put(SignInState(step = SignInStep.RESET, email = email, accountFailure = sent.takeIf { it != AccountResult.DONE }))
            }
            else -> {
                // コードが違うだけなら、コードの段に残す。時間が経っていたら、パスワードからやり直す
                val stay = current.step == SignInStep.CODE && reason != SignInFailure.CODE_SESSION_EXPIRED
                put(SignInState(step = if (stay) SignInStep.CODE else SignInStep.SIGN_IN, failure = reason))
            }
        }
    }
}

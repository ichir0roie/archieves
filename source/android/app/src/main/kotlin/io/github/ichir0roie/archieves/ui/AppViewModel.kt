package io.github.ichir0roie.archieves.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.ichir0roie.archieves.api.ApiException
import io.github.ichir0roie.archieves.api.ArchievesApi
import io.github.ichir0roie.archieves.api.GameSheetRead
import io.github.ichir0roie.archieves.auth.Auth
import io.github.ichir0roie.archieves.auth.SignInFailure
import io.github.ichir0roie.archieves.auth.SignInRequiredException
import io.github.ichir0roie.archieves.auth.SignInResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

private const val TAG = "AppViewModel"

enum class LoadFailure {
    /** 圏外・時間切れ */
    OFFLINE,

    /** ログインはできたが、API に本人の行が無い。Web でプロフィールを登録する */
    NOT_REGISTERED,
    SERVER,
}

/** 読み込むもの。読み直している間と失敗したときも、前に読んだ value は出したままにする */
data class Loadable<out T>(
    val value: T? = null,
    val loading: Boolean = false,
    val failure: LoadFailure? = null,
)

data class SignInState(
    val codeRequired: Boolean = false,
    val busy: Boolean = false,
    val failure: SignInFailure? = null,
    /** 使っている途中でログインが切れて、ここに戻った */
    val expired: Boolean = false,
)

sealed interface AppState {
    /** 端末のログインを確かめている */
    data object Starting : AppState

    data class SignedOut(
        val signIn: SignInState = SignInState(),
    ) : AppState

    data class SignedIn(
        val log: Loadable<ScoreLog> = Loadable(),
        /** 一覧の上に開いているゲーム */
        val openGame: OpenGame? = null,
    ) : AppState
}

data class OpenGame(
    val id: Int,
    val sheet: Loadable<GameSheetRead> = Loadable(),
)

class AppViewModel(
    private val auth: Auth,
    private val api: ArchievesApi,
) : ViewModel() {
    private val mutableState = MutableStateFlow<AppState>(AppState.Starting)
    val state: StateFlow<AppState> = mutableState.asStateFlow()

    private var logJob: Job? = null
    private var sheetJob: Job? = null

    init {
        viewModelScope.launch {
            if (auth.isSignedIn()) enter() else mutableState.value = AppState.SignedOut()
        }
    }

    fun signIn(
        email: String,
        password: String,
    ) = submit { auth.signIn(email, password) }

    fun confirmCode(code: String) = submit { auth.confirmCode(code) }

    fun signOut() {
        leave(AppState.SignedOut())
        viewModelScope.launch { auth.signOut() }
    }

    /** @param year null なら、ゲームのある一番新しい年 */
    fun loadLog(year: Int? = null) {
        logJob?.cancel()
        updateSignedIn { it.copy(log = it.log.copy(loading = true, failure = null)) }
        logJob =
            load(
                read = { readLog(year) },
                show = { result -> updateSignedIn { it.copy(log = result(it.log)) } },
            )
    }

    fun openGame(gameId: Int) {
        sheetJob?.cancel()
        updateSignedIn { it.copy(openGame = OpenGame(gameId, Loadable(loading = true))) }
        sheetJob =
            load(
                read = { api.gameSheet(gameId) },
                show = { result ->
                    updateSignedIn { it.copy(openGame = it.openGame?.copy(sheet = result(it.openGame.sheet))) }
                },
            )
    }

    fun closeGame() {
        sheetJob?.cancel()
        updateSignedIn { it.copy(openGame = null) }
    }

    private fun enter() {
        mutableState.value = AppState.SignedIn()
        loadLog()
    }

    private fun leave(to: AppState.SignedOut) {
        logJob?.cancel()
        sheetJob?.cancel()
        mutableState.value = to
    }

    private fun submit(attempt: suspend () -> SignInResult) {
        val current = (mutableState.value as? AppState.SignedOut)?.signIn ?: return
        if (current.busy) return
        mutableState.value = AppState.SignedOut(current.copy(busy = true, failure = null))
        viewModelScope.launch {
            when (val result = attempt()) {
                SignInResult.Done -> enter()
                SignInResult.CodeRequired -> mutableState.value = AppState.SignedOut(SignInState(codeRequired = true))
                is SignInResult.Failed ->
                    mutableState.value =
                        AppState.SignedOut(
                            SignInState(
                                codeRequired = current.codeRequired && result.reason != SignInFailure.CODE_SESSION_EXPIRED,
                                failure = result.reason,
                            ),
                        )
            }
        }
    }

    private suspend fun readLog(requestedYear: Int?): ScoreLog {
        val years = api.gameYears()
        val year = requestedYear?.takeIf { it in years } ?: years.firstOrNull() ?: return ScoreLog(years, null, emptyList())
        return coroutineScope {
            val games = async { api.gamesOfYear(year) }
            val scores = async { api.gameScoresOfYear(year) }
            ScoreLog(years, year, monthsOf(games.await(), scores.await()))
        }
    }

    private fun <T> load(
        read: suspend () -> T,
        show: ((Loadable<T>) -> Loadable<T>) -> Unit,
    ): Job =
        viewModelScope.launch {
            try {
                val value = read()
                show { Loadable(value) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SignInRequiredException) {
                Log.w(TAG, "ログインが切れた", e)
                leave(AppState.SignedOut(SignInState(expired = true)))
            } catch (e: ApiException) {
                Log.w(TAG, "読み込めなかった", e)
                when (e.status) {
                    401 -> leave(AppState.SignedOut(SignInState(expired = true)))
                    404 -> show { it.copy(loading = false, failure = LoadFailure.NOT_REGISTERED) }
                    else -> show { it.copy(loading = false, failure = LoadFailure.SERVER) }
                }
            } catch (e: IOException) {
                Log.w(TAG, "読み込めなかった", e)
                show { it.copy(loading = false, failure = LoadFailure.OFFLINE) }
            }
        }

    private fun updateSignedIn(change: (AppState.SignedIn) -> AppState.SignedIn) =
        mutableState.update { if (it is AppState.SignedIn) change(it) else it }
}

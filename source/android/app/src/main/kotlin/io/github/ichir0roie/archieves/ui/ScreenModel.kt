package io.github.ichir0roie.archieves.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.ichir0roie.archieves.AppContainer
import io.github.ichir0roie.archieves.state.Attempt
import io.github.ichir0roie.archieves.state.Calls
import io.github.ichir0roie.archieves.state.LoadFailure
import io.github.ichir0roie.archieves.state.Loadable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 画面ごとの状態の持ち主。画面が戻る操作で消えるまで残る(向きを変えても残る) */
abstract class ScreenModel(
    protected val app: AppContainer,
) : ViewModel() {
    /**
     * 読み込んで、結果を入れる。読んでいる間と失敗したときも、前に読んだ値は残す。
     *
     * @param what ログに残す、何を読もうとしたか
     * @param expected 画面が受けて知らせるステータス(無かった 404 など)。エラーの集積に送らない
     */
    protected fun <T> MutableStateFlow<Loadable<T>>.load(
        what: String,
        expected: Set<Int> = emptySet(),
        read: suspend () -> T,
    ): Job {
        update { it.copy(loading = true, failure = null) }
        return viewModelScope.launch {
            when (val result = app.calls.attempt(what, expected, read)) {
                is Attempt.Done -> value = Loadable(result.value)
                is Attempt.Failed -> update { it.copy(loading = false, failure = result.failure) }
            }
        }
    }
}

/**
 * 件数の多くなる一覧を、先頭から少しずつ読んだもの。
 *
 * @property items 読めた分。まだ一度も読めていなければ null
 * @property hasMore まだ続きがある
 */
data class Paged<out T>(
    val items: List<T>? = null,
    val loading: Boolean = false,
    val failure: LoadFailure? = null,
    val hasMore: Boolean = false,
)

/** 一度に読む件数 */
const val PAGE_SIZE = 50

/**
 * 続きを読む一覧。読んでいる間に先頭に増えた行で同じ行がもう一度届くことがあるので、id で重なりを除く。
 *
 * @param loadPage skip 件を飛ばして limit 件を読む
 */
class PagedLoader<T, K>(
    private val scope: CoroutineScope,
    private val calls: Calls,
    private val what: String,
    private val idOf: (T) -> K,
    private val loadPage: suspend (skip: Int, limit: Int) -> List<T>,
) {
    val state = MutableStateFlow(Paged<T>())
    private var job: Job? = null

    /** 先頭から読み直す。読み終えていた件数までは、一度に読む */
    fun reload() = read(skip = 0, limit = maxOf(PAGE_SIZE, state.value.items?.size ?: 0), keep = false)

    fun loadMore() {
        if (!state.value.loading) read(skip = state.value.items?.size ?: 0, limit = PAGE_SIZE, keep = true)
    }

    /** 一件を、書き換えた応答で差し替える */
    fun replace(item: T) = state.update { paged -> paged.copy(items = paged.items?.map { if (idOf(it) == idOf(item)) item else it }) }

    /** 一件を一覧から外す(戻した・消したもの) */
    fun remove(id: K) = state.update { paged -> paged.copy(items = paged.items?.filterNot { idOf(it) == id }) }

    private fun read(
        skip: Int,
        limit: Int,
        keep: Boolean,
    ) {
        job?.cancel()
        state.update { it.copy(loading = true, failure = null) }
        job =
            scope.launch {
                when (val result = calls.attempt(what) { loadPage(skip, limit) }) {
                    is Attempt.Done ->
                        state.update { paged ->
                            val kept = if (keep) paged.items.orEmpty() else emptyList()
                            val seen = kept.map(idOf).toSet()
                            Paged(
                                items = kept + result.value.filterNot { idOf(it) in seen },
                                hasMore = result.value.size == limit,
                            )
                        }
                    is Attempt.Failed -> state.update { it.copy(loading = false, failure = result.failure) }
                }
            }
    }
}

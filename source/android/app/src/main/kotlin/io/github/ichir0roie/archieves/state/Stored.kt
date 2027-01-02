package io.github.ichir0roie.archieves.state

import io.github.ichir0roie.archieves.data.LocalStore
import io.github.ichir0roie.archieves.data.StoreKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 端末に置く、利用者ごとの小さな値(好み・前回の選び方)。画面は value を見て、set で書く */
class Stored<T>(
    private val store: LocalStore,
    private val scope: CoroutineScope,
    private val key: StoreKey<T>,
    /** 端末にあった値が今の決まりに合うか。合わなければ既定の値にする */
    private val isValid: (T) -> Boolean = { true },
) {
    private val mutableValue = MutableStateFlow(key.default())
    val value: StateFlow<T> = mutableValue.asStateFlow()

    private var userId: String? = null

    /** 利用者が替わった。null はサインアウト */
    suspend fun open(userId: String?) {
        this.userId = userId
        mutableValue.value = userId?.let { store.load(it, key) }?.takeIf(isValid) ?: key.default()
    }

    fun set(value: T) {
        mutableValue.value = value
        val id = userId ?: return
        scope.launch { store.save(id, key, value) }
    }
}

package com.am24.packmybag.presentation.history

import com.am24.packmybag.domain.AssetPeriod
import com.am24.packmybag.domain.HistoryException
import com.am24.packmybag.domain.HistoryProblem
import com.am24.packmybag.domain.PortfolioPeriod
import com.am24.packmybag.presentation.PortfolioScope
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class AssetHistoryKey(val owner: PortfolioScope, val assetId: String, val period: AssetPeriod)
internal data class PortfolioHistoryKey(val owner: PortfolioScope, val period: PortfolioPeriod)

internal data class ChartHistoryState<K, T>(
    val key: K? = null,
    val data: T? = null,
    val loading: Boolean = true,
    val problem: HistoryProblem? = null,
    val retryAt: Instant? = null,
) {
    fun forKey(request: K): ChartHistoryState<K, T> =
        if (key == request) this else ChartHistoryState(key = request, retryAt = retryAt)
}

/** Owned by the investment ViewModel. All state mutations run on its dispatcher. */
internal class ChartHistoryLoader<K, T>(
    private val scope: CoroutineScope,
    private val accepts: (K) -> Boolean,
    private val now: () -> Instant = Instant::now,
    private val fetch: suspend (K) -> T,
) {
    private val mutableState = MutableStateFlow(ChartHistoryState<K, T>())
    val state = mutableState.asStateFlow()
    private val requestLock = Mutex()
    private var job: Job? = null
    private var retryAt: Instant? = null

    fun refresh(key: K, invalidate: Boolean = false) {
        if (!accepts(key)) return
        val previous = state.value.forKey(key)
        if (state.value.key == key && previous.loading && !invalidate) return
        job?.cancel()
        val deadline = retryAt?.takeIf { it.isAfter(now()) }
        if (deadline != null) {
            mutableState.value = previous.copy(loading = false, problem = HistoryProblem.RateLimited, retryAt = deadline)
            return
        }
        mutableState.value = previous.copy(loading = true, problem = null, retryAt = null)
        job = scope.launch {
            requestLock.withLock {
                if (!accepts(key)) return@withLock
                try {
                    val data = fetch(key)
                    currentCoroutineContext().ensureActive()
                    if (accepts(key)) mutableState.value = ChartHistoryState(key, data, loading = false)
                } catch (failure: HistoryException) {
                    currentCoroutineContext().ensureActive()
                    if (!accepts(key)) return@withLock
                    val temporary = when (failure.problem) {
                        HistoryProblem.Connection, HistoryProblem.ProviderUnavailable,
                        HistoryProblem.RateLimited, HistoryProblem.Timeout, HistoryProblem.Busy, HistoryProblem.Service -> true
                        else -> false
                    }
                    retryAt = failure.retryAfterSeconds?.let { now().plusSeconds(it) }
                    mutableState.value = ChartHistoryState(
                        key, state.value.data.takeIf { temporary }, false, failure.problem, retryAt,
                    )
                }
            }
        }
    }

    fun updateData(key: K, transform: (T) -> T) {
        val current = state.value
        if (current.key != key || !accepts(key)) return
        val data = current.data ?: return
        mutableState.value = current.copy(data = transform(data))
    }

    fun clear() {
        job?.cancel()
        retryAt = null
        mutableState.value = ChartHistoryState()
    }
}

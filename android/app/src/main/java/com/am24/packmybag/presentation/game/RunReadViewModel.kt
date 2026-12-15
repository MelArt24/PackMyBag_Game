package com.am24.packmybag.presentation.game

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.am24.packmybag.data.game.*
import com.am24.packmybag.domain.AuthException
import java.math.BigDecimal
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class RunRead<T>(val revision: Int, val data: T? = null, val failed: Boolean = false)

internal abstract class RunReadViewModel<T> : ViewModel() {
    private val mutableRead = MutableStateFlow<RunRead<T>?>(null)
    val read = mutableRead.asStateFlow()
    private var job: Job? = null

    protected abstract suspend fun fetch(): T

    fun load(revision: Int, retry: Boolean = false) {
        if (!retry && read.value?.revision == revision) return
        job?.cancel()
        mutableRead.value = RunRead(revision)
        job = viewModelScope.launch {
            val result = try {
                RunRead(revision, fetch())
            } catch (_: GameApiException) {
                RunRead(revision, failed = true)
            } catch (_: AuthException) {
                RunRead(revision, failed = true)
            }
            ensureActive()
            mutableRead.value = result
        }
    }
}

internal data class PortfolioDetails(val portfolio: Portfolio, val history: PortfolioHistory)

internal class PortfolioViewModel(
    private val game: GameViewModel,
    private val sessionId: String,
    private val gameId: String,
) : RunReadViewModel<PortfolioDetails>() {
    override suspend fun fetch(): PortfolioDetails = coroutineScope {
        val history = async { game.repository.portfolioHistory(sessionId, gameId) }
        val portfolio = game.state.value.portfolio?.takeIf { it.simulationId == gameId }
            ?: game.repository.portfolio(sessionId, gameId)
        val snapshots = history.await()
        if (portfolio.simulationId != gameId || snapshots.simulationId != gameId) {
            throw GameApiException(0, null)
        }
        PortfolioDetails(portfolio, snapshots)
    }
}

internal class VenturesViewModel(
    private val game: GameViewModel,
    private val sessionId: String,
    private val gameId: String,
) : RunReadViewModel<Ventures>() {
    override suspend fun fetch(): Ventures = game.repository.ventures(sessionId, gameId)

    fun invest(revision: Int, expectedDay: Int, offerId: String, amount: BigDecimal): Boolean {
        val overview = read.value?.takeIf { it.revision == revision }?.data ?: return false
        val offer = overview.offer?.takeIf { it.offerId == offerId } ?: return false
        if (overview.currentDay != expectedDay || overview.investmentRestriction(offer) != null) return false
        if (!amount.isAllowedInvestment(overview.cashBalanceUsd)) return false
        return game.invest(gameId, expectedDay, revision, offerId, amount)
    }
}

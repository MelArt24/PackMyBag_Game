package com.am24.portfolio

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.time.Clock
import java.util.UUID

internal class PortfolioService(
    private val findActive: (UUID) -> PortfolioState?,
    private val currentPrices: (PortfolioState) -> Map<UUID, BigDecimal>,
    private val clock: Clock = Clock.systemUTC(),
) {
    suspend fun findActivePortfolio(userId: UUID): Portfolio? {
        val state = withContext(Dispatchers.IO) { findActive(userId) } ?: return null
        return value(state)
    }

    fun value(state: PortfolioState): Portfolio {
        return calculatePortfolio(state, currentPrices(state), clock.instant())
    }
}

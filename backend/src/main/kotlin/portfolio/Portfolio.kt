package com.am24.portfolio

import java.math.BigDecimal
import java.util.UUID

internal data class PortfolioPosition(
    val assetId: UUID,
    val ticker: String,
    val name: String,
    val quantity: BigDecimal,
    val averageCostUsd: BigDecimal,
    val currentPriceUsd: BigDecimal,
    val status: String,
)

internal data class PortfolioState(
    val simulationId: UUID,
    val initialCashUsd: BigDecimal,
    val cashBalanceUsd: BigDecimal,
    val positions: List<PortfolioPosition>,
    val lockedCapitalUsd: BigDecimal,
    val realizedPnlUsd: BigDecimal,
    val currentDay: Int,
)

internal data class PortfolioHolding(
    val position: PortfolioPosition,
    val costBasisUsd: BigDecimal,
    val marketValueUsd: BigDecimal,
    val unrealizedPnlUsd: BigDecimal,
    val unrealizedPnlPct: BigDecimal?,
)

internal data class Portfolio(
    val state: PortfolioState,
    val holdingsValueUsd: BigDecimal,
    val costBasisUsd: BigDecimal,
    val unrealizedPnlUsd: BigDecimal,
    val equityUsd: BigDecimal,
    val totalPnlUsd: BigDecimal,
    val totalPnlPct: BigDecimal,
    val holdings: List<PortfolioHolding>,
)

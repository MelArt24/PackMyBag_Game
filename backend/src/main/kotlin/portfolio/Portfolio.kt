package com.am24.portfolio

import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

internal data class PortfolioPosition(
    val assetId: UUID,
    val ticker: String,
    val name: String,
    val quantity: BigDecimal,
    val averageCostUsd: BigDecimal,
)

internal data class PortfolioState(
    val simulationId: UUID,
    val initialCashUsd: BigDecimal,
    val cashBalanceUsd: BigDecimal,
    val positions: List<PortfolioPosition>,
)

// Stored portfolio responses and snapshots can contain these status values.
internal enum class QuoteStatus { FRESH, STALE, UNAVAILABLE }

internal enum class ValuationStatus {
    COMPLETE,
    STALE_QUOTES,
    UNAVAILABLE
}

internal data class PortfolioHolding(
    val position: PortfolioPosition,
    val currentPriceUsd: BigDecimal?,
    val costBasisUsd: BigDecimal,
    val marketValueUsd: BigDecimal?,
    val unrealizedPnlUsd: BigDecimal?,
    val unrealizedPnlPct: BigDecimal?,
    val quotedAt: Instant?,
    val quoteStatus: QuoteStatus,
)

internal data class Portfolio(
    val simulationId: UUID,
    val initialCashUsd: BigDecimal,
    val cashBalanceUsd: BigDecimal,
    val holdingsValueUsd: BigDecimal?,
    val totalValueUsd: BigDecimal?,
    val totalPnlUsd: BigDecimal?,
    val totalPnlPct: BigDecimal?,
    val valuationStatus: ValuationStatus,
    val valuedAt: Instant,
    val holdings: List<PortfolioHolding>,
)

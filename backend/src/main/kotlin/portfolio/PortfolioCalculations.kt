package com.am24.portfolio

import com.am24.trading.MONEY_SCALE
import com.am24.trading.PRICE_SCALE
import java.math.BigDecimal
import java.math.RoundingMode.HALF_UP
import java.time.Instant
import java.util.UUID

internal fun calculatePortfolio(
    state: PortfolioState,
    prices: Map<UUID, BigDecimal>,
    valuedAt: Instant,
): Portfolio {
    val holdings = state.positions.map { position -> valueHolding(position, prices[position.assetId]) }
    val status = if (holdings.any { it.currentPriceUsd == null }) ValuationStatus.UNAVAILABLE else ValuationStatus.COMPLETE
    val holdingsValue = if (status == ValuationStatus.UNAVAILABLE) null else {
        holdings.fold(BigDecimal.ZERO.setScale(MONEY_SCALE)) { sum, holding ->
            sum.add(requireNotNull(holding.marketValueUsd))
        }
    }
    val totalValue = holdingsValue?.add(state.cashBalanceUsd)
    val totalPnl = totalValue?.subtract(state.initialCashUsd)
    return Portfolio(
        state.simulationId, state.initialCashUsd, state.cashBalanceUsd, holdingsValue, totalValue, totalPnl,
        totalPnl?.let { percentage(it, state.initialCashUsd) }, status, valuedAt, holdings,
    )
}

private fun valueHolding(position: PortfolioPosition, currentPrice: BigDecimal?): PortfolioHolding {
    val price = currentPrice?.setScale(PRICE_SCALE, HALF_UP)?.takeIf { it.signum() > 0 }
    val costBasis = position.quantity.multiply(position.averageCostUsd).setScale(MONEY_SCALE, HALF_UP)
    val marketValue = price?.let { position.quantity.multiply(it).setScale(MONEY_SCALE, HALF_UP) }
    val pnl = marketValue?.subtract(costBasis)
    return PortfolioHolding(
        position, price, costBasis, marketValue, pnl, pnl?.let { percentage(it, costBasis) },
        null,
        if (price == null) QuoteStatus.UNAVAILABLE else QuoteStatus.FRESH,
    )
}

private fun percentage(pnl: BigDecimal, basis: BigDecimal): BigDecimal? =
    if (basis.signum() == 0) null else pnl.movePointRight(2).divide(basis, 2, HALF_UP)

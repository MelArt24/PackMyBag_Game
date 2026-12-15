package com.am24.portfolio

import com.am24.trading.MONEY_SCALE
import java.math.BigDecimal
import java.math.RoundingMode.HALF_UP

internal fun calculatePortfolio(state: PortfolioState): Portfolio {
    val holdings = state.positions.map { position ->
        val cost = (position.quantity * position.averageCostUsd).setScale(MONEY_SCALE, HALF_UP)
        val value = (position.quantity * position.currentPriceUsd).setScale(MONEY_SCALE, HALF_UP)
        val pnl = value - cost
        PortfolioHolding(position, cost, value, pnl, if (cost.signum() == 0) null else percentage(pnl, cost))
    }
    val value = holdings.sumOf { it.marketValueUsd }.setScale(MONEY_SCALE)
    val cost = holdings.sumOf { it.costBasisUsd }.setScale(MONEY_SCALE)
    val equity = state.cashBalanceUsd + value + state.lockedCapitalUsd
    val pnl = equity - state.initialCashUsd
    return Portfolio(state, value, cost, value - cost, equity, pnl, percentage(pnl, state.initialCashUsd), holdings)
}

internal fun percentage(pnl: BigDecimal, basis: BigDecimal) = pnl.movePointRight(2).divide(basis, 2, HALF_UP)

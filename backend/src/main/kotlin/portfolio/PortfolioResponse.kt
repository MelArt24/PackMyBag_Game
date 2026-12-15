package com.am24.portfolio

import com.am24.trading.MONEY_SCALE
import kotlinx.serialization.Serializable
import java.math.BigDecimal
import com.am24.game.config.GameConfig
import com.am24.trading.QUANTITY_SCALE

@Serializable
internal data class PortfolioResponse(
    val simulationId: String,
    val initialCashUsd: String,
    val cashBalanceUsd: String,
    val currentDay: Int,
    val holdingsValueUsd: String,
    val costBasisUsd: String,
    val unrealizedPnlUsd: String,
    val realizedPnlUsd: String,
    val lockedCapitalUsd: String,
    val equityUsd: String,
    val totalPnlUsd: String,
    val totalPnlPct: String,
    val holdings: List<PortfolioHoldingResponse>,
)

@Serializable
internal data class PortfolioHoldingResponse(
    val assetId: String,
    val ticker: String,
    val name: String,
    val status: String,
    val quantity: String,
    val averageCostUsd: String,
    val costBasisUsd: String,
    val currentPriceUsd: String,
    val marketValueUsd: String,
    val unrealizedPnlUsd: String,
    val unrealizedPnlPct: String?,
)

internal fun Portfolio.toResponse() = PortfolioResponse(
    state.simulationId.toString(), state.initialCashUsd.money(), state.cashBalanceUsd.money(), state.currentDay,
    holdingsValueUsd.money(), costBasisUsd.money(), unrealizedPnlUsd.money(), state.realizedPnlUsd.money(),
    state.lockedCapitalUsd.money(), equityUsd.money(), totalPnlUsd.money(), totalPnlPct.toPlainString(),
    holdings.map { it.toResponse() },
)

private fun PortfolioHolding.toResponse() = PortfolioHoldingResponse(
    position.assetId.toString(), position.ticker, position.name, position.status,
    position.quantity.setScale(QUANTITY_SCALE).toPlainString(),
    position.averageCostUsd.setScale(GameConfig.WAC_SCALE).toPlainString(),
    costBasisUsd.money(), position.currentPriceUsd.money(), marketValueUsd.money(),
    unrealizedPnlUsd.money(), unrealizedPnlPct?.toPlainString(),
)

private fun BigDecimal.money() = setScale(MONEY_SCALE).toPlainString()

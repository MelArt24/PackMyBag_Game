package com.am24.portfolio

import com.am24.trading.MONEY_SCALE
import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.math.RoundingMode

@Serializable
internal data class PortfolioResponse(
    val simulationId: String,
    val initialCashUsd: String,
    val cashBalanceUsd: String,
    val holdingsValueUsd: String?,
    val totalValueUsd: String?,
    val totalPnlUsd: String?,
    val totalPnlPct: String?,
    val valuationStatus: String,
    val valuedAt: String,
    val holdings: List<PortfolioHoldingResponse>,
)

@Serializable
internal data class PortfolioHoldingResponse(
    val assetId: String,
    val ticker: String,
    val name: String,
    val quantity: String,
    val averageCostUsd: String,
    val costBasisUsd: String,
    val currentPriceUsd: String?,
    val marketValueUsd: String?,
    val unrealizedPnlUsd: String?,
    val unrealizedPnlPct: String?,
    val quotedAt: String?,
    val quoteStatus: String,
)

internal fun Portfolio.toResponse() = PortfolioResponse(
    simulationId = simulationId.toString(),
    initialCashUsd = initialCashUsd.toDecimalString(MONEY_SCALE),
    cashBalanceUsd = cashBalanceUsd.toDecimalString(MONEY_SCALE),
    holdingsValueUsd = holdingsValueUsd?.toDecimalString(MONEY_SCALE),
    totalValueUsd = totalValueUsd?.toDecimalString(MONEY_SCALE),
    totalPnlUsd = totalPnlUsd?.toDecimalString(MONEY_SCALE),
    totalPnlPct = totalPnlPct?.toDecimalString(2),
    valuationStatus = valuationStatus.name,
    valuedAt = valuedAt.toString(),
    holdings = holdings.map { it.toResponse() },
)

private fun PortfolioHolding.toResponse() = PortfolioHoldingResponse(
    assetId = position.assetId.toString(),
    ticker = position.ticker,
    name = position.name,
    quantity = position.quantity.toDecimalString(LEGACY_QUANTITY_SCALE),
    averageCostUsd = position.averageCostUsd.toDecimalString(LEGACY_PRICE_SCALE),
    costBasisUsd = costBasisUsd.toDecimalString(MONEY_SCALE),
    currentPriceUsd = currentPriceUsd?.toDecimalString(LEGACY_PRICE_SCALE),
    marketValueUsd = marketValueUsd?.toDecimalString(MONEY_SCALE),
    unrealizedPnlUsd = unrealizedPnlUsd?.toDecimalString(MONEY_SCALE),
    unrealizedPnlPct = unrealizedPnlPct?.toDecimalString(2),
    quotedAt = quotedAt?.toString(),
    quoteStatus = quoteStatus.name,
)

internal fun BigDecimal.toDecimalString(scale: Int): String =
    setScale(scale, RoundingMode.UNNECESSARY).toPlainString()

internal const val LEGACY_PRICE_SCALE = 10
private const val LEGACY_QUANTITY_SCALE = 12

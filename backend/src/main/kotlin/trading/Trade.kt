package com.am24.trading

import com.am24.progression.ProgressionAward
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

internal enum class TradeSide { BUY, SELL }

// request
internal data class TradeCommand(
    val clientRequestId: UUID,
    val simulationId: UUID,
    val assetId: UUID,
    val side: TradeSide,
    val quantity: BigDecimal,
    val expectedDay: Int,
)

// response
internal data class ExecutedTrade(
    val transactionId: UUID,
    val clientRequestId: UUID,
    val simulationId: UUID,
    val assetId: UUID,
    val side: TradeSide,
    val quantity: BigDecimal,
    val unitPriceUsd: BigDecimal,
    val grossAmountUsd: BigDecimal,
    val feeUsd: BigDecimal,
    val realizedPnlUsd: BigDecimal?,
    val executedAt: Instant,
    val gameDay: Int,
)

internal data class TradeExecution(
    val trade: ExecutedTrade, val replayed: Boolean, val progression: ProgressionAward? = null,
)

// parameters of a specific trade
internal data class TradeAmounts(
    val quantity: BigDecimal,
    val unitPriceUsd: BigDecimal,
    val grossAmountUsd: BigDecimal,
    val feeUsd: BigDecimal,
    val realizedPnlUsd: BigDecimal?,
)

// full result of calculation
internal data class TradeCalculation(
    val amounts: TradeAmounts,
    val cashBalanceUsd: BigDecimal,
    val remainingQuantity: BigDecimal,
    val averageCostUsd: BigDecimal,
)

internal enum class TradeFailure {
    INVALID_QUANTITY,
    MINIMUM_BUY_AMOUNT,
    INVALID_PRICE,
    INVALID_FINANCIAL_STATE,
    UNSUPPORTED_PRECISION,
    NUMERIC_OVERFLOW,
    ZERO_GROSS_AMOUNT,
    INSUFFICIENT_CASH,
    INSUFFICIENT_HOLDINGS,
    SIMULATION_NOT_FOUND,
    SIMULATION_INACTIVE,
    ASSET_NOT_FOUND,
    ASSET_BANKRUPT,
    STALE_DAY,
    IDEMPOTENCY_CONFLICT,
}

// Precision and capacity failures can also originate in stored values or market data.
internal class TradeValidationException(val failure: TradeFailure, val invalidInternalInput: Boolean = false) :
    IllegalArgumentException(failure.name)

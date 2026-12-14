package com.am24.trading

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
    val executedAt: Instant,
)

internal data class TradeExecution(val trade: ExecutedTrade, val replayed: Boolean)

// parameters of a specific trade
internal data class TradeAmounts(
    val quantity: BigDecimal,
    val unitPriceUsd: BigDecimal,
    val grossAmountUsd: BigDecimal,
    val feeUsd: BigDecimal,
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
    INVALID_QUANTITY_STEP,
    QUANTITY_STEP_MISMATCH,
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
    UNSUPPORTED_ASSET,
    QUOTE_UNAVAILABLE,
    IDEMPOTENCY_CONFLICT,
}

// Precision and capacity failures can also originate in stored values or market data.
internal class TradeValidationException(val failure: TradeFailure, val invalidInternalInput: Boolean = false) :
    IllegalArgumentException(failure.name)

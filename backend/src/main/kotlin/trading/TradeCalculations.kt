package com.am24.trading

import java.math.BigDecimal
import java.math.RoundingMode

internal const val QUANTITY_SCALE = 12
internal const val PRICE_SCALE = 10
internal const val MONEY_SCALE = 2

private val zeroPrice = BigDecimal.ZERO.setScale(PRICE_SCALE)
private val zeroMoney = BigDecimal.ZERO.setScale(MONEY_SCALE)
private val maxQuantity = BigDecimal("9999999999999999.999999999999")

internal fun normalizeTradeQuantity(quantity: BigDecimal): BigDecimal {
    if (quantity.signum() <= 0) reject(TradeFailure.INVALID_QUANTITY)
    return quantity.fit(28, QUANTITY_SCALE)
}

internal fun validateQuantity(quantity: BigDecimal, quantityStep: BigDecimal): BigDecimal {
    val normalized = normalizeTradeQuantity(quantity)
    val step = validateStep(quantityStep)
    if (normalized.remainder(step).signum() != 0) reject(TradeFailure.QUANTITY_STEP_MISMATCH)
    return normalized
}

internal fun calculateTradeAmounts(
    quantity: BigDecimal,
    quantityStep: BigDecimal,
    quotePriceUsd: BigDecimal,
): TradeAmounts {
    val normalizedQuantity = validateQuantity(quantity, quantityStep)
    if (quotePriceUsd.signum() <= 0) reject(TradeFailure.INVALID_PRICE)
    val unitPriceUsd = quotePriceUsd.fit(24, PRICE_SCALE, RoundingMode.HALF_UP, invalidInternalInput = true)
    if (unitPriceUsd.signum() == 0) reject(TradeFailure.INVALID_PRICE)

    val gross = normalizedQuantity.multiply(unitPriceUsd).fit(20, MONEY_SCALE, RoundingMode.HALF_UP)
    if (gross.signum() == 0) reject(TradeFailure.ZERO_GROSS_AMOUNT)
    return TradeAmounts(normalizedQuantity, unitPriceUsd, gross, zeroMoney)
}

internal fun calculateTrade(
    side: TradeSide,
    quantity: BigDecimal,
    quantityStep: BigDecimal,
    quotePriceUsd: BigDecimal,
    cashBalanceUsd: BigDecimal,
    heldQuantity: BigDecimal,
    averageCostUsd: BigDecimal,
): TradeCalculation {
    val amounts = calculateTradeAmounts(quantity, quantityStep, quotePriceUsd)
    val cash = cashBalanceUsd.fit(20, MONEY_SCALE, invalidInternalInput = true)
    val held = heldQuantity.fit(28, QUANTITY_SCALE, invalidInternalInput = true)
    val average = averageCostUsd.fit(24, PRICE_SCALE, invalidInternalInput = true)
    if (cash.signum() < 0 || held.signum() < 0 || average.signum() < 0) {
        reject(TradeFailure.INVALID_FINANCIAL_STATE)
    }

    return when (side) {
        TradeSide.BUY -> {
            val remainingCash = cash.subtract(amounts.grossAmountUsd)
            if (remainingCash.signum() < 0) reject(TradeFailure.INSUFFICIENT_CASH)
            val newQuantity = held.add(amounts.quantity).fit(28, QUANTITY_SCALE)
            val newAverage = held.multiply(average).add(amounts.grossAmountUsd)
                .divide(newQuantity, PRICE_SCALE, RoundingMode.HALF_UP)
                .fit(24, PRICE_SCALE)
            TradeCalculation(amounts, remainingCash, newQuantity, newAverage)
        }
        TradeSide.SELL -> {
            val remainingQuantity = held.subtract(amounts.quantity)
            if (remainingQuantity.signum() < 0) reject(TradeFailure.INSUFFICIENT_HOLDINGS)
            val remainingCash = cash.add(amounts.grossAmountUsd).fit(20, MONEY_SCALE)
            val remainingAverage = if (remainingQuantity.signum() == 0) zeroPrice else average
            TradeCalculation(amounts, remainingCash, remainingQuantity, remainingAverage)
        }
    }
}

private fun validateStep(quantityStep: BigDecimal): BigDecimal {
    if (quantityStep.signum() <= 0) reject(TradeFailure.INVALID_QUANTITY_STEP)
    return quantityStep.fit(28, QUANTITY_SCALE, invalidInternalInput = true)
}

private fun BigDecimal.fit(
    precision: Int,
    scale: Int,
    rounding: RoundingMode = RoundingMode.UNNECESSARY,
    invalidInternalInput: Boolean = false,
): BigDecimal {
    if (signum() == 0) return BigDecimal.ZERO.setScale(scale)
    val integerDigits = precision().toLong() - scale()
    if (integerDigits > precision - scale) reject(TradeFailure.NUMERIC_OVERFLOW, invalidInternalInput)
    if (rounding == RoundingMode.UNNECESSARY && stripTrailingZeros().scale() > scale) {
        reject(TradeFailure.UNSUPPORTED_PRECISION, invalidInternalInput)
    }
    if (integerDigits < -scale) return BigDecimal.ZERO.setScale(scale)
    val normalized = setScale(scale, rounding)
    if (normalized.precision() > precision) reject(TradeFailure.NUMERIC_OVERFLOW, invalidInternalInput)
    return normalized
}

private fun reject(failure: TradeFailure, invalidInternalInput: Boolean = false): Nothing =
    throw TradeValidationException(failure, invalidInternalInput)

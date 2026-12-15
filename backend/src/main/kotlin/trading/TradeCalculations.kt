package com.am24.trading

import com.am24.game.config.GameConfig
import com.am24.game.config.GameConfig.WAC_SCALE
import java.math.BigDecimal
import java.math.RoundingMode
import java.math.RoundingMode.HALF_UP

internal const val QUANTITY_SCALE = GameConfig.QUANTITY_SCALE
internal const val MONEY_SCALE = GameConfig.USD_SCALE

internal fun normalizeTradeQuantity(quantity: BigDecimal): BigDecimal {
    if (quantity.signum() <= 0) reject(TradeFailure.INVALID_QUANTITY)
    return quantity.fit(28, QUANTITY_SCALE)
}

internal fun calculateTrade(
    side: TradeSide,
    quantity: BigDecimal,
    priceUsd: BigDecimal,
    cashBalanceUsd: BigDecimal,
    heldQuantity: BigDecimal,
    averageCostUsd: BigDecimal,
): TradeCalculation {
    val shares = normalizeTradeQuantity(quantity)
    val price = priceUsd.fit(20, MONEY_SCALE, HALF_UP, invalidInternalInput = true)
    if (price.signum() <= 0) reject(TradeFailure.INVALID_PRICE)
    val gross = shares.multiply(price).fit(20, MONEY_SCALE, HALF_UP)
    val fee = gross.multiply(GameConfig.commissionRate).setScale(MONEY_SCALE, HALF_UP)
    val cash = cashBalanceUsd.fit(20, MONEY_SCALE, invalidInternalInput = true)
    val held = heldQuantity.fit(28, QUANTITY_SCALE, invalidInternalInput = true)
    val average = averageCostUsd.fit(28, WAC_SCALE, invalidInternalInput = true)
    if (cash.signum() < 0 || held.signum() < 0 || average.signum() < 0) {
        reject(TradeFailure.INVALID_FINANCIAL_STATE)
    }

    return when (side) {
        TradeSide.BUY -> {
            if (gross < GameConfig.minimumPurchaseUsd) reject(TradeFailure.MINIMUM_BUY_AMOUNT)
            val debit = gross + fee
            if (cash < debit) reject(TradeFailure.INSUFFICIENT_CASH)
            val remaining = (held + shares).fit(28, QUANTITY_SCALE)
            val newAverage = (held * average + debit).divide(remaining, WAC_SCALE, HALF_UP).fit(28, WAC_SCALE)
            TradeCalculation(TradeAmounts(shares, price, gross, fee, null), cash - debit, remaining, newAverage)
        }
        TradeSide.SELL -> {
            if (shares > held) reject(TradeFailure.INSUFFICIENT_HOLDINGS)
            val remaining = held - shares
            if (gross.signum() == 0 && remaining.signum() != 0) reject(TradeFailure.ZERO_GROSS_AMOUNT)
            val proceeds = gross - fee
            val realized = (proceeds - shares * average).fit(20, MONEY_SCALE, HALF_UP)
            val newAverage = if (remaining.signum() == 0) BigDecimal.ZERO.setScale(WAC_SCALE) else average
            TradeCalculation(
                TradeAmounts(shares, price, gross, fee, realized),
                (cash + proceeds).fit(20, MONEY_SCALE), remaining, newAverage,
            )
        }
    }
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

package com.am24.packmybag.presentation.game

import com.am24.packmybag.data.game.TradeSide
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

private const val quantityScale = 6
private val maxUnits = BigInteger.TEN.pow(28) - BigInteger.ONE
private val commission = BigDecimal("0.0025")
private val halfCent = BigDecimal("0.005")
private val quantityFormat = Regex("[0-9]+(?:\\.[0-9]+)?")

internal fun tradeQuantity(input: String, decimalSeparator: Char): BigDecimal? {
    if (input.length > 64) return null
    val normalized = input.map { character ->
        when {
            character == decimalSeparator -> '.'
            character.isDigit() -> character.digitToInt().digitToChar()
            else -> character
        }
    }.joinToString("")
    if (!quantityFormat.matches(normalized)) return null
    val quantity = normalized.toBigDecimal().stripTrailingZeros()
    return quantity.takeIf {
        it.signum() > 0 && it.scale() <= quantityScale && it.precision() - it.scale() <= 22
    }?.setScale(quantityScale)
}

internal data class TradeAmounts(val gross: BigDecimal, val fee: BigDecimal) {
    fun total(side: TradeSide): BigDecimal = when (side) {
        TradeSide.BUY -> gross + fee
        TradeSide.SELL -> gross - fee
    }

    fun isAllowed(side: TradeSide, quantity: BigDecimal, cash: BigDecimal, held: BigDecimal): Boolean {
        if (gross.precision() > 20) return false
        return when (side) {
            TradeSide.BUY -> gross >= BigDecimal.ONE && total(side) <= cash
            TradeSide.SELL -> quantity <= held && (gross.signum() > 0 || quantity.compareTo(held) == 0)
        }
    }
}

internal fun tradeAmounts(price: BigDecimal, quantity: BigDecimal): TradeAmounts {
    val gross = (price * quantity).setScale(2, RoundingMode.HALF_UP)
    return TradeAmounts(gross, (gross * commission).setScale(2, RoundingMode.HALF_UP))
}

internal fun maxBuyQuantity(price: BigDecimal, cash: BigDecimal): BigDecimal {
    val zero = BigDecimal.ZERO.setScale(quantityScale)
    if (price.signum() <= 0 || cash < BigDecimal.ONE) return zero

    // Search integer millionths. Gross can round down by up to half a cent.
    var lower = BigInteger.ZERO
    var upper = (cash + halfCent).divide(price, quantityScale, RoundingMode.DOWN)
        .unscaledValue().min(maxUnits)
    while (lower < upper) {
        val middle = (lower + upper + BigInteger.ONE).shiftRight(1)
        val totals = tradeAmounts(price, BigDecimal(middle, quantityScale))
        if (totals.total(TradeSide.BUY) <= cash) lower = middle
        else upper = middle - BigInteger.ONE
    }
    val quantity = BigDecimal(lower, quantityScale)
    return quantity.takeIf { tradeAmounts(price, it).gross >= BigDecimal.ONE } ?: zero
}

internal fun quantityAtPercent(max: BigDecimal, percent: Int): BigDecimal =
    (max * percent.toBigDecimal()).movePointLeft(2).setScale(quantityScale, RoundingMode.DOWN)

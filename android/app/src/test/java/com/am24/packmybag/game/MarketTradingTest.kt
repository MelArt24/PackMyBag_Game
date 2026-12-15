package com.am24.packmybag.game

import com.am24.packmybag.data.game.PricePoint
import com.am24.packmybag.data.game.TradeSide
import com.am24.packmybag.presentation.game.*
import com.am24.packmybag.presentation.history.HistoryPeriod
import com.am24.packmybag.presentation.history.forPeriod
import java.math.BigDecimal
import org.junit.Assert.*
import org.junit.Test

class MarketTradingTest {
    @Test
    fun acceptsLocalizedFractionsAndRejectsUnsupportedQuantities() {
        assertEquals("1.000001".toBigDecimal(), tradeQuantity("1,000001", ','))
        assertEquals("0.125000".toBigDecimal(), tradeQuantity("0.1250000", '.'))
        assertNull(tradeQuantity("0.0000001", '.'))
        assertNull(tradeQuantity("0", '.'))
        assertNull(tradeQuantity("1e-6", '.'))
        assertNull(tradeQuantity("10000000000000000000000", '.'))
    }

    @Test
    fun roundsGrossBeforeFeeAndUsesFeeOnBothSides() {
        val amounts = tradeAmounts("2.00".toBigDecimal(), "0.997500".toBigDecimal())
        assertEquals("2.00".toBigDecimal(), amounts.gross)
        assertEquals("0.01".toBigDecimal(), amounts.fee)
        assertEquals("2.01".toBigDecimal(), amounts.total(TradeSide.BUY))
        assertEquals("1.99".toBigDecimal(), amounts.total(TradeSide.SELL))
    }

    @Test
    fun maxBuyFindsGreatestAffordableMillionthIncludingFeeRounding() {
        val cash = "2.00".toBigDecimal()
        val price = "1.00".toBigDecimal()
        val quantity = maxBuyQuantity(price, cash)
        assertEquals("1.994999".toBigDecimal(), quantity)
        assertTrue(tradeAmounts(price, quantity).total(TradeSide.BUY) <= cash)
        assertTrue(tradeAmounts(price, quantity + "0.000001".toBigDecimal()).total(TradeSide.BUY) > cash)
        assertEquals("1.004999".toBigDecimal(), maxBuyQuantity(price, BigDecimal.ONE))
        assertEquals("0.000000".toBigDecimal(), maxBuyQuantity(price, "0.99".toBigDecimal()))
        assertEquals("0.498749".toBigDecimal(), quantityAtPercent(quantity, 25))
    }

    @Test
    fun enforcesRoundedBuyMinimumAndAllowsOnlyFullLiquidationAtZeroGross() {
        val zero = BigDecimal.ZERO
        val one = BigDecimal.ONE
        val cash = "10.00".toBigDecimal()
        val price = "0.01".toBigDecimal()
        val tiny = "0.000001".toBigDecimal()
        val roundedZero = tradeAmounts(price, tiny)
        assertFalse(roundedZero.isAllowed(TradeSide.BUY, tiny, cash, zero))
        assertFalse(roundedZero.isAllowed(TradeSide.SELL, tiny, cash, one))
        assertTrue(roundedZero.isAllowed(TradeSide.SELL, tiny, cash, tiny))
        assertFalse(roundedZero.isAllowed(TradeSide.SELL, tiny, cash, zero))
        assertTrue(tradeAmounts(price, one).isAllowed(TradeSide.SELL, one, cash, BigDecimal.TEN))
        assertTrue(tradeAmounts(one, "0.995".toBigDecimal()).isAllowed(TradeSide.BUY, one, cash, zero))
    }

    @Test
    fun filtersByCompletedGameDayAndKeepsDayZeroAndBankruptcyPrices() {
        val dayZero = PricePoint(0, BigDecimal.TEN)
        assertEquals(listOf(dayZero), listOf(dayZero).forPeriod(HistoryPeriod.Week))
        val history = (0..35).map { PricePoint(it, if (it >= 32) BigDecimal.ZERO else BigDecimal.TEN) }
        assertEquals((29..35).toList(), history.asReversed().forPeriod(HistoryPeriod.Week).map { it.day })
        assertEquals((22..35).toList(), history.forPeriod(HistoryPeriod.Fortnight).map { it.day })
        assertEquals((6..35).toList(), history.forPeriod(HistoryPeriod.Month).map { it.day })
        assertEquals(history, history.forPeriod(HistoryPeriod.All))
        assertEquals(List(4) { BigDecimal.ZERO }, history.forPeriod(HistoryPeriod.Week).takeLast(4).map { it.priceUsd })
    }
}

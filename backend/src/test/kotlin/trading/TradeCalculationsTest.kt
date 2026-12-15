package com.am24.trading

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TradeCalculationsTest {
    @Test
    fun `normalizes fractional shares without rounding away significant digits`() {
        assertEquals("0.000001", normalizeTradeQuantity("0.0000010".toBigDecimal()).toPlainString())
        for (q in listOf("0", "-1")) fails(TradeFailure.INVALID_QUANTITY) { normalizeTradeQuantity(q.toBigDecimal()) }
        fails(TradeFailure.UNSUPPORTED_PRECISION) { normalizeTradeQuantity("0.0000001".toBigDecimal()) }
        fails(TradeFailure.NUMERIC_OVERFLOW) { normalizeTradeQuantity("1E22".toBigDecimal()) }
    }

    @Test
    fun `price and gross round half up before minimum and commission checks`() {
        val buy = trade(TradeSide.BUY, "0.5", "1.985")
        assertEquals("1.99", buy.amounts.unitPriceUsd.toPlainString())
        assertEquals("1.00", buy.amounts.grossAmountUsd.toPlainString())
        assertEquals("0.00", buy.amounts.feeUsd.toPlainString())
        assertEquals(null, buy.amounts.realizedPnlUsd)
        fails(TradeFailure.MINIMUM_BUY_AMOUNT) { trade(TradeSide.BUY, "0.5", "1.98") }
        for (p in listOf("0.004", "-1", "0")) fails(TradeFailure.INVALID_PRICE) { trade(TradeSide.BUY, "1", p) }
    }

    @Test
    fun `debit includes half cent fee rounded up and updates weighted cost`() {
        val first = trade(TradeSide.BUY, "1", "2", "2.01")
        assertEquals("0.00", first.cashBalanceUsd.toPlainString())
        assertEquals("2.01000000", first.averageCostUsd.toPlainString())
        val next = trade(TradeSide.BUY, "2", "2", "4.01", "1", "2.01")
        assertEquals("2.00666667", next.averageCostUsd.toPlainString())
        fails(TradeFailure.INSUFFICIENT_CASH) { trade(TradeSide.BUY, "1", "2", "2") }
    }

    @Test
    fun `partial sale subtracts commission and rounds loss only after subtracting basis`() {
        val sale = trade(TradeSide.SELL, "0.5", "4", "0", "1", "3.99")
        assertEquals("1.99", sale.cashBalanceUsd.toPlainString())
        assertEquals("-0.01", sale.amounts.realizedPnlUsd.toString())
        assertEquals("3.99000000", sale.averageCostUsd.toPlainString())
        assertEquals("0.500000", sale.remainingQuantity.toPlainString())
        fails(TradeFailure.INSUFFICIENT_HOLDINGS) { trade(TradeSide.SELL, "1", "2", held = "0.999999") }
    }

    @Test
    fun `only full liquidation can have zero cent proceeds`() {
        val sale = trade(TradeSide.SELL, "0.000001", "1", "0", "0.000001", "10000")
        assertEquals("0.00", sale.cashBalanceUsd.toPlainString())
        assertEquals("-0.01", sale.amounts.realizedPnlUsd.toString())
        assertEquals("0.000000", sale.remainingQuantity.toPlainString())
        assertEquals("0.00000000", sale.averageCostUsd.toPlainString())
        fails(TradeFailure.ZERO_GROSS_AMOUNT) { trade(TradeSide.SELL, "0.000001", "1", held = "1") }
        assertEquals("0.50", trade(TradeSide.SELL, "1", "0.50", "0", "1").cashBalanceUsd.toPlainString())
    }

    @Test
    fun `checks stored inputs and database capacity before writes`() {
        val max = "999999999999999999.99"
        fails(TradeFailure.INVALID_FINANCIAL_STATE) { trade(TradeSide.BUY, "1", "1", "-1") }
        fails(TradeFailure.NUMERIC_OVERFLOW) { trade(TradeSide.BUY, "2", max) }
        fails(TradeFailure.NUMERIC_OVERFLOW) { trade(TradeSide.SELL, "1", "1", max, "1") }
        fails(TradeFailure.NUMERIC_OVERFLOW) { trade(TradeSide.BUY, "1", "1", held = "9999999999999999999999") }
        fails(TradeFailure.NUMERIC_OVERFLOW) { trade(TradeSide.SELL, "2", "1", "0", "2", max) }
    }

    private fun trade(
        side: TradeSide,
        quantity: String,
        price: String,
        cash: String = "100.00",
        held: String = "0",
        average: String = "0",
    ) = calculateTrade(
        side, quantity.toBigDecimal(), price.toBigDecimal(),
        cash.toBigDecimal(), held.toBigDecimal(), average.toBigDecimal(),
    )

    private fun fails(expected: TradeFailure, block: () -> Unit) {
        assertEquals(expected, assertFailsWith<TradeValidationException>(block = block).failure)
    }
}

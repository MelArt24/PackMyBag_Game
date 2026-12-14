package com.am24.trading

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TradeCalculationsTest {
    @Test
    fun `accepts whole and fractional multiples and exact trailing zeros`() {
        assertEquals("2.000000000000", validateQuantity("2".toBigDecimal(), "1".toBigDecimal()).toPlainString())
        assertEquals("0.375000000000", validateQuantity(
            "0.3750000000000".toBigDecimal(), "0.125".toBigDecimal(),
        ).toPlainString())
    }

    @Test
    fun `rejects invalid quantities and steps without rounding`() {
        fails(TradeFailure.INVALID_QUANTITY) { amounts("0", "1") }
        fails(TradeFailure.INVALID_QUANTITY) { amounts("-1", "1") }
        fails(TradeFailure.INVALID_QUANTITY_STEP) { amounts("1", "1", "0") }
        fails(TradeFailure.QUANTITY_STEP_MISMATCH) { amounts("0.3", "1", "0.2") }
        fails(TradeFailure.UNSUPPORTED_PRECISION) { amounts("1.0000000000001", "1") }
        fails(TradeFailure.UNSUPPORTED_PRECISION) { amounts("1E-2147483647", "1") }
        fails(TradeFailure.UNSUPPORTED_PRECISION) { amounts("1", "1", "0.0000000000001") }
    }

    @Test
    fun `rounds execution price before gross and rounds cent ties up`() {
        val trade = amounts("1", "1.00499999995")
        assertEquals("1.0050000000".toBigDecimal(), trade.unitPriceUsd)
        assertEquals("1.01".toBigDecimal(), trade.grossAmountUsd)
        assertEquals("0.00".toBigDecimal(), trade.feeUsd)
        assertEquals("1.00".toBigDecimal(), amounts("1", "1.00499999994").grossAmountUsd)
    }

    @Test
    fun `rejects invalid prices and trades below half a cent`() {
        fails(TradeFailure.INVALID_PRICE) { amounts("1", "-1") }
        fails(TradeFailure.INVALID_PRICE) { amounts("1", "0") }
        fails(TradeFailure.INVALID_PRICE) { amounts("1", "0.00000000004") }
        fails(TradeFailure.ZERO_GROSS_AMOUNT) { amounts("1", "0.0049999999") }
        assertEquals("0.01".toBigDecimal(), amounts("1", "0.005").grossAmountUsd)
    }

    @Test
    fun `uses the rounded debit for the first and subsequent acquisition costs`() {
        val first = trade(TradeSide.BUY, "0.5", "2.01", cash = "3.02")
        assertEquals("2.01".toBigDecimal(), first.cashBalanceUsd)
        assertEquals("0.500000000000".toBigDecimal(), first.remainingQuantity)
        assertEquals("2.0200000000".toBigDecimal(), first.averageCostUsd)

        val second = trade(TradeSide.BUY, "1", "2.005", cash = "2.01", held = "0.5", average = "2.02")
        assertEquals("0.00".toBigDecimal(), second.cashBalanceUsd)
        assertEquals("1.500000000000".toBigDecimal(), second.remainingQuantity)
        assertEquals("2.0133333333".toBigDecimal(), second.averageCostUsd)
    }

    @Test
    fun `credits partial and full sells and retains average only while held`() {
        val partial = trade(TradeSide.SELL, "0.5", "3.01", cash = "0", held = "1.5", average = "2.02")
        assertEquals("1.51".toBigDecimal(), partial.cashBalanceUsd)
        assertEquals("1.000000000000".toBigDecimal(), partial.remainingQuantity)
        assertEquals("2.0200000000".toBigDecimal(), partial.averageCostUsd)

        val full = trade(TradeSide.SELL, "1", "3.01", cash = "1.51", held = "1", average = "2.02")
        assertEquals("4.52".toBigDecimal(), full.cashBalanceUsd)
        assertEquals("0.000000000000".toBigDecimal(), full.remainingQuantity)
        assertEquals("0.0000000000".toBigDecimal(), full.averageCostUsd)
    }

    @Test
    fun `rejects insufficient cash and holdings`() {
        fails(TradeFailure.INSUFFICIENT_CASH) { trade(TradeSide.BUY, "1", "1.005", cash = "1.00") }
        fails(TradeFailure.INSUFFICIENT_HOLDINGS) { trade(TradeSide.SELL, "1", "1", held = "0.99") }
    }

    @Test
    fun `enforces database capacities on inputs and calculated results`() {
        val maxQuantity = "9999999999999999.999999999999"
        val maxPrice = "99999999999999.9999999999"
        val maxCash = "999999999999999999.99"
        assertEquals(maxQuantity.toBigDecimal(), amounts(maxQuantity, "0.0000000001").quantity)
        assertEquals(maxPrice.toBigDecimal(), amounts("1", maxPrice).unitPriceUsd)
        assertEquals(maxCash.toBigDecimal(), amounts("100000", "9999999999999.9999999000").grossAmountUsd)
        fails(TradeFailure.NUMERIC_OVERFLOW) { amounts("10000000000000000", "1") }
        fails(TradeFailure.NUMERIC_OVERFLOW) { amounts("1", "99999999999999.99999999995") }
        fails(TradeFailure.NUMERIC_OVERFLOW) { amounts("10000000000", "100000000") }
        fails(TradeFailure.NUMERIC_OVERFLOW) {
            trade(TradeSide.BUY, "1", "1", held = maxQuantity)
        }
        fails(TradeFailure.NUMERIC_OVERFLOW) {
            trade(TradeSide.BUY, "0.000000000001", maxPrice)
        }
        fails(TradeFailure.NUMERIC_OVERFLOW) {
            trade(TradeSide.SELL, "1", "0.01", cash = maxCash, held = "1")
        }
        fails(TradeFailure.UNSUPPORTED_PRECISION) {
            trade(TradeSide.BUY, "1", "1", cash = "100.001")
        }
    }

    private fun amounts(quantity: String, price: String, step: String = "0.000000000001") =
        calculateTradeAmounts(quantity.toBigDecimal(), step.toBigDecimal(), price.toBigDecimal())

    private fun trade(
        side: TradeSide,
        quantity: String,
        price: String,
        cash: String = "100.00",
        held: String = "0",
        average: String = "0",
    ) = calculateTrade(
        side, quantity.toBigDecimal(), "0.000000000001".toBigDecimal(), price.toBigDecimal(),
        cash.toBigDecimal(), held.toBigDecimal(), average.toBigDecimal(),
    )

    private fun fails(expected: TradeFailure, block: () -> Unit) {
        assertEquals(expected, assertFailsWith<TradeValidationException>(block = block).failure)
    }
}

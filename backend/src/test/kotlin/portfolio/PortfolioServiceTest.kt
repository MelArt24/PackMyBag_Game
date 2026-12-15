package com.am24.portfolio

import java.math.BigDecimal
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PortfolioServiceTest {
    private val empty = PortfolioState(UUID.randomUUID(), BigDecimal("10000.00"), BigDecimal("10000.00"),
        emptyList(), BigDecimal("0.00"), BigDecimal("0.00"), 1)

    private fun holding(quantity: String, average: String, price: String) = PortfolioPosition(
        UUID.randomUUID(), "ABC", "Test", quantity.toBigDecimal(), average.toBigDecimal(),
        price.toBigDecimal(), if (price == "0.00") "BANKRUPT" else "ACTIVE",
    )

    @Test fun cashOnly() {
        val response = calculatePortfolio(empty).toResponse()
        assertEquals("10000.00", response.equityUsd)
        assertEquals("0.00", response.totalPnlPct)
        assertEquals("0.00", response.holdingsValueUsd)
        assertEquals(emptyList(), response.holdings)
    }

    @Test fun fractionalHoldingsBankruptcyAndLockedCapital() {
        val response = calculatePortfolio(empty.copy(
            cashBalanceUsd = BigDecimal("9475.00"), lockedCapitalUsd = BigDecimal("500.00"),
            realizedPnlUsd = BigDecimal("5.00"),
            positions = listOf(holding("0.125", "160.00000001", "200.00"), holding("1", "10", "0.00")),
        )).toResponse()
        assertEquals("30.00", response.costBasisUsd)
        assertEquals("25.00", response.holdingsValueUsd)
        assertEquals("-5.00", response.unrealizedPnlUsd)
        assertEquals("5.00", response.realizedPnlUsd)
        assertEquals("10000.00", response.equityUsd)
        assertEquals("0.00", response.totalPnlUsd)
        assertEquals("25.00", response.holdings.first().unrealizedPnlPct)
        assertEquals("BANKRUPT", response.holdings.last().status)
        assertEquals("0.00", response.holdings.last().marketValueUsd)
        assertEquals("-100.00", response.holdings.last().unrealizedPnlPct)
    }

    @Test fun roundsEachHoldingBeforeAggregationAndHandlesZeroBasis() {
        val result = calculatePortfolio(empty.copy(cashBalanceUsd = BigDecimal("9899.48"),
            positions = List(2) { holding("0.005", "0.01", "1.00") }))
        assertEquals(BigDecimal("0.02"), result.holdingsValueUsd)
        assertEquals(BigDecimal("-1.01"), result.totalPnlPct)
        assertNull(result.holdings.first().unrealizedPnlPct)
    }
}

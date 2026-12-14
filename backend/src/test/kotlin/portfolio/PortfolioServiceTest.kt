package com.am24.portfolio

import kotlinx.coroutines.runBlocking
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PortfolioServiceTest {
    private val now = Instant.parse("2026-12-05T15:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val prices = mutableMapOf<UUID, BigDecimal>()
    private val owner = UUID.randomUUID()
    private val simulation = UUID.randomUUID()

    @Test
    fun `empty portfolio is complete and valued at available cash`() {
        val result = value("510.25")
        assertEquals(ValuationStatus.COMPLETE, result.valuationStatus)
        assertEquals(now, result.valuedAt)
        assertTrue(result.holdings.isEmpty())
        assertEquals(BigDecimal("0.00"), result.holdingsValueUsd)
        assertEquals(BigDecimal("510.25"), result.totalValueUsd)
        assertEquals(BigDecimal("10.25"), result.totalPnlUsd)
        assertEquals(BigDecimal("2.05"), result.totalPnlPct)
    }

    @Test
    fun `price values fractional remaining position after sale`() {
        val position = position("0.250000000000", "200.0000000000")
        quote(position, "300")
        val result = value("475.00", position)
        val holding = result.holdings.single()
        assertEquals(simulation, result.simulationId)
        assertEquals(position, holding.position)
        assertEquals(QuoteStatus.FRESH, holding.quoteStatus)
        assertNull(holding.quotedAt)
        assertEquals(ValuationStatus.COMPLETE, result.valuationStatus)
        assertEquals(BigDecimal("300.0000000000"), holding.currentPriceUsd)
        assertEquals(BigDecimal("50.00"), holding.costBasisUsd)
        assertEquals(BigDecimal("75.00"), holding.marketValueUsd)
        assertEquals(BigDecimal("25.00"), holding.unrealizedPnlUsd)
        assertEquals(BigDecimal("50.00"), holding.unrealizedPnlPct)
        assertEquals(BigDecimal("550.00"), result.totalValueUsd)
        assertEquals(BigDecimal("50.00"), result.totalPnlUsd)
        assertEquals(BigDecimal("10.00"), result.totalPnlPct)
    }

    @Test
    fun `round each holding before aggregation and divide only after scaling to percent`() {
        val first = position("1.000000000000", "1.5050000000")
        val second = position("1.000000000000", "1.5050000000")
        quote(first, "1.00499999996")
        quote(second, "1.005")
        val result = value("494.00", first, second)
        for (holding in result.holdings) {
            assertEquals(BigDecimal("1.51"), holding.costBasisUsd)
            assertEquals(BigDecimal("1.01"), holding.marketValueUsd)
            assertEquals(BigDecimal("-0.50"), holding.unrealizedPnlUsd)
            assertEquals(BigDecimal("-33.11"), holding.unrealizedPnlPct)
        }
        assertEquals(BigDecimal("2.02"), result.holdingsValueUsd)
        assertEquals(BigDecimal("-3.98"), result.totalPnlUsd)
        assertEquals(BigDecimal("-0.80"), result.totalPnlPct)
    }

    @Test
    fun `zero cost basis leaves holding percentage null`() {
        val position = position("1.000000000000", "0.0000000000")
        quote(position, "10")
        val holding = value("500.00", position).holdings.single()
        assertEquals(BigDecimal("0.00"), holding.costBasisUsd)
        assertEquals(BigDecimal("10.00"), holding.unrealizedPnlUsd)
        assertNull(holding.unrealizedPnlPct)
    }

    @Test
    fun `missing quote suppresses totals and preserves independently known values`() {
        val fresh = position("1.000000000000", "10.0000000000")
        val stale = position("0.500000000000", "20.0000000000")
        val missing = position("0.125000000000", "80.0000000000")
        quote(fresh, "12")
        quote(stale, "24")
        val result = value("470.00", fresh, stale, missing)
        assertEquals(ValuationStatus.UNAVAILABLE, result.valuationStatus)
        assertEquals(BigDecimal("470.00"), result.cashBalanceUsd)
        assertNull(result.holdingsValueUsd)
        assertNull(result.totalValueUsd)
        assertNull(result.totalPnlUsd)
        assertNull(result.totalPnlPct)
        assertEquals(listOf(QuoteStatus.FRESH, QuoteStatus.FRESH, QuoteStatus.UNAVAILABLE),
            result.holdings.map { it.quoteStatus })
        assertEquals(listOf(BigDecimal("12.00"), BigDecimal("12.00"), null),
            result.holdings.map { it.marketValueUsd })
        val unpriced = result.holdings.last()
        assertEquals(missing, unpriced.position)
        assertEquals(BigDecimal("10.00"), unpriced.costBasisUsd)
        assertNull(unpriced.currentPriceUsd)
        assertNull(unpriced.unrealizedPnlUsd)
        assertNull(unpriced.unrealizedPnlPct)
        assertNull(unpriced.quotedAt)
    }

    @Test
    fun `missing active simulation yields no portfolio for the supplied user`() = runBlocking {
        val caller = UUID.randomUUID()
        val service = PortfolioService({ userId ->
            assertEquals(caller, userId)
            null
        }, { prices }, clock)
        assertNull(service.findActivePortfolio(caller))
    }

    private fun value(cash: String, vararg positions: PortfolioPosition): Portfolio = runBlocking {
        val service = PortfolioService({ userId ->
            assertEquals(owner, userId)
            PortfolioState(simulation, BigDecimal("500.00"), BigDecimal(cash), positions.toList())
        }, { prices }, clock)
        assertNotNull(service.findActivePortfolio(owner))
    }

    private fun position(quantity: String, average: String) =
        PortfolioPosition(UUID.randomUUID(), "TEST", "Test Asset", BigDecimal(quantity), BigDecimal(average))

    private fun quote(position: PortfolioPosition, price: String) {
        prices[position.assetId] = price.toBigDecimal()
    }
}

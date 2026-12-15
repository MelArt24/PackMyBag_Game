package com.am24.ventures

import com.am24.progression.ProgressionAward

import com.am24.game.config.*
import com.am24.game.market.GlobalTrend
import com.am24.game.market.Trend
import com.am24.portfolio.*
import com.am24.simulation.GameError
import com.am24.simulation.LockedSimulation
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import java.util.UUID
import kotlin.test.*

class VenturesTest {
    private val run = LockedSimulation(UUID.randomUUID(), true, BigDecimal("3000.00"), 13, 12L,
        GlobalTrend(MarketTrend.BULL, Trend(BigDecimal.ZERO, 2)))
    private val offer = Offer(UUID.randomUUID(), StartupTemplate.CLOUD_NEST, 13, 15)
    private val order = Order(UUID.randomUUID(), offer.id, 13, BigDecimal("100.00"))

    @Test fun scheduleIsDeterministicAndCoversEveryTemplate() {
        val seen = mutableSetOf<StartupTemplate>()
        for (seed in 0L..100L) {
            var previous: StartupTemplate? = null
            for (day in 1..60) {
                val template = nextTemplate(seed, day, previous)
                if (day !in 13..55 step 3) {
                    assertNull(template)
                    continue
                }
                assertNotNull(template)
                assertEquals(template, nextTemplate(seed, day, previous))
                assertNotEquals(previous, template)
                assertTrue(day >= template.category.firstDay && template.category.maturity(day) <= 60)
                seen.add(template)
                previous = template
            }
        }
        assertEquals(StartupConfig.templates.toSet(), seen)
    }

    @Test fun inclusiveWindowsAndLastMaturity() {
        assertEquals(listOf(13, 14, 15), (12..16).filter(offer::available))
        for (category in StartupConfig.categories) {
            val last = 61 - category.termDays
            val start = last - (last - 13) % 3
            val window = offer.copy(template = StartupConfig.templates.first { it.category == category },
                from = start, until = start + 2)
            val entry = invest(run.copy(day = last), listOf(window), order.copy(day = last)) { null }
            assertEquals(60, entry.maturity)
            assertFalse(window.available(last + 1))
            val funded = window.copy(investment = entry)
            assertNull(funded.resolve(42, 59))
            assertEquals(assertNotNull(funded.resolve(42, 60)), funded.resolve(42, 60))
        }
    }

    @Test fun exactOddsBoundariesAndGrossPayouts() {
        for (category in StartupConfig.categories) {
            val cut = category.success.probability
            val end = cut + category.partialLoss.probability
            val unit = BigDecimal("0.00000001")
            fun result(draw: BigDecimal) = category.settle(order.amount, draw)
            assertEquals("SUCCESS", result(cut - unit).outcome)
            assertEquals("PARTIAL_LOSS", result(cut).outcome)
            assertEquals(result(cut), result(end - unit))
            assertEquals(Settlement("FAILURE", BigDecimal("0.00")), result(end))
            assertEquals(listOf("140.00", "250.00", "500.00")[category.ordinal], result(BigDecimal.ZERO).payout.toPlainString())
            assertEquals(listOf("70.00", "50.00", "30.00")[category.ordinal], result(cut).payout.toPlainString())
        }
        assertEquals(BigDecimal("250.03"), StartupCategory.GROWTH.settle(BigDecimal("100.01"), BigDecimal.ZERO).payout)
    }

    @Test fun validationRejectsWithoutWriting() {
        fun reject(code: String, state: LockedSimulation = run, input: Order = order, offers: List<Offer> = listOf(offer)) {
            assertEquals(code, assertFailsWith<GameError> { invest(state, offers, input) { fail() } }.code)
        }
        reject("GAME_INACTIVE", run.copy(active = false))
        reject("STALE_DAY", run.copy(day = 14))
        reject("INSUFFICIENT_CASH", run.copy(cashBalanceUsd = BigDecimal.ZERO))
        for (amount in listOf("99.99", "3000.01", "100.001"))
            reject("INVALID_AMOUNT", input = order.copy(amount = BigDecimal(amount)))
        reject("OFFER_UNAVAILABLE", offers = emptyList())
        reject("OFFER_UNAVAILABLE", offers = listOf(offer.copy(template = StartupTemplate.FUSION_HORIZON)))
        reject("OFFER_UNAVAILABLE", run.copy(day = 16), order.copy(day = 16))
        val active = (1..3).map {
            val id = UUID.randomUUID()
            offer.copy(id = id, investment = Investment(UUID.randomUUID(), order.copy(request = UUID.randomUUID(), offer = id), 17))
        }
        reject("INVESTMENT_LIMIT", offers = active + offer)
    }

    @Test fun normalizedReceiptReplaysEvenAfterSettlementAndPrincipalPreservesEquity() {
        fun parse(amount: String) = parseOrder("""{"clientRequestId":"${order.request}","offerId":"${offer.id}",
            "expectedDay":13,"amountUsd":"$amount"}""")
        assertEquals(order, parse("100"))
        assertFailsWith<GameError> { parse("100.000") }
        val input = parse("3000")
        var writes = 0
        val award = ProgressionAward(emptyList(), 20, 1, 2, 100)
        val entry = invest(run, listOf(offer), input) {
            writes++
            award
        }
        val funded = offer.copy(investment = entry)
        val view = overview(run, listOf(funded))
        assertNull(view.offer)
        val json = Json.encodeToString(view)
        assertFalse("outcome" in json || "seed" in json)
        val locked = view.active.single().amountUsd.toBigDecimal()
        val portfolio = PortfolioState(UUID.randomUUID(), run.cashBalanceUsd, run.cashBalanceUsd - locked,
            emptyList(), locked, BigDecimal.ZERO, run.day)
        assertEquals("3000.00", calculatePortfolio(portfolio).toResponse().equityUsd)
        val history = listOf(offer.copy(investment = funded.resolve(run.seed, 17)))
        val archived = run.copy(active = false, day = 20)
        assertNull(overview(archived, listOf(offer)).offer)
        val replay = invest(archived, history, parse("3000.00")) { writes++; null }
        assertEquals(entry.receipt(offer.template), replay.receipt(offer.template))
        assertEquals(award, replay.progression)
        assertEquals(1, writes)
        assertEquals("REQUEST_ID_REUSED", assertFailsWith<GameError> { invest(run, history, order) { null } }.code)
        assertEquals("OFFER_UNAVAILABLE", assertFailsWith<GameError> {
            invest(run, listOf(funded), order.copy(request = UUID.randomUUID())) { null }
        }.code)
    }
}

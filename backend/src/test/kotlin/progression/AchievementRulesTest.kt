package com.am24.progression

import com.am24.portfolio.QuoteStatus
import com.am24.portfolio.Portfolio
import com.am24.portfolio.PortfolioHolding
import com.am24.portfolio.PortfolioPosition
import com.am24.portfolio.ValuationStatus
import com.am24.progression.AchievementCode.*
import java.math.BigDecimal.ZERO
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

class AchievementRulesTest {
    @Test
    fun accountMilestones() {
        assertEquals(emptySet(), AchievementRules.account(AccountActivity(false, 0, 0)))
        assertEquals(setOf(ACCOUNT_OPENED), AchievementRules.account(AccountActivity(true, 0, 0)))
        assertEquals(setOf(ACCOUNT_OPENED, FIRST_STEPS), AchievementRules.account(AccountActivity(true, 1, 0)))
        assertEquals(setOf(ACCOUNT_OPENED, FIRST_SALE), AchievementRules.account(AccountActivity(true, 0, 1)))
        val firstTrades = setOf(ACCOUNT_OPENED, FIRST_STEPS, FIRST_SALE)
        assertEquals(firstTrades, AchievementRules.account(AccountActivity(true, 5, 4)))
        assertEquals(firstTrades + ACTIVE_TRADER, AchievementRules.account(AccountActivity(true, 5, 5)))
        assertEquals(firstTrades + ACTIVE_TRADER, AchievementRules.account(AccountActivity(true, 25, 24)))
        assertEquals(firstTrades + ACTIVE_TRADER + MARKET_VETERAN,
            AchievementRules.account(AccountActivity(true, 25, 25)))
    }

    @Test
    fun onlyDistinctPositiveHoldingsQualify() {
        val holdings = List(5) { holding("1") }
        val ignored = listOf(holding("0"), holding("-1"), holdings.first())
        val expected = listOf(emptySet(), setOf(DIVERSIFIED), setOf(DIVERSIFIED), setOf(DIVERSIFIED, PORTFOLIO_BUILDER))
        for ((index, count) in (2..5).withIndex()) {
            val portfolio = valuation("100", ValuationStatus.UNAVAILABLE).copy(holdings = holdings.take(count) + ignored)
            assertEquals(expected[index], AchievementRules.diversification(portfolio))
        }
    }

    @Test
    fun portfolioReturnUsesExactAmountsAtEveryThreshold() {
        val green = setOf(INTO_THE_GREEN)
        val bull = green + BULL_RIDER
        val master = bull + MARKET_MASTER
        val cases = mapOf(
            "104.999" to emptySet(), "105" to green, "105.001" to green,
            "109.999" to green, "110" to bull, "110.001" to bull,
            "124.999" to bull, "125" to master, "125.001" to master,
            "89.999" to setOf(REALITY_CHECK), "90" to setOf(REALITY_CHECK), "90.001" to emptySet(),
        )
        for ((total, expected) in cases) {
            assertEquals(expected, AchievementRules.performance(valuation(total)), total)
        }
        assertEquals(emptySet(), AchievementRules.performance(valuation("130", ValuationStatus.STALE_QUOTES)))
        assertEquals(emptySet(), AchievementRules.performance(valuation("85", ValuationStatus.STALE_QUOTES)))
        assertEquals(emptySet(), AchievementRules.performance(valuation("130", ValuationStatus.UNAVAILABLE)))
    }

    @Test
    fun durationUsesElapsedDays() {
        val start = Instant.parse("2026-03-25T12:00:00Z")
        val week = start.plus(Duration.ofDays(7))
        val month = start.plus(Duration.ofDays(30))
        assertEquals(emptySet(), AchievementRules.duration(start, week.minusNanos(1)))
        assertEquals(setOf(PATIENT_INVESTOR), AchievementRules.duration(start, week))
        assertEquals(setOf(PATIENT_INVESTOR), AchievementRules.duration(start, month.minusNanos(1)))
        assertEquals(setOf(PATIENT_INVESTOR, LONG_TERM_INVESTOR), AchievementRules.duration(start, month))
    }

    private fun holding(quantity: String): PortfolioHolding {
        val position = PortfolioPosition(UUID.randomUUID(), "TEST", "Test", quantity.toBigDecimal(), ZERO)
        return PortfolioHolding(position, null, ZERO, null, null, null, null, QuoteStatus.UNAVAILABLE)
    }
}

internal fun valuation(total: String, status: ValuationStatus = ValuationStatus.COMPLETE): Portfolio {
    val initial = "100".toBigDecimal()
    val cash = "70".toBigDecimal()
    val value = total.toBigDecimal().takeUnless { status == ValuationStatus.UNAVAILABLE }
    return Portfolio(UUID.randomUUID(), initial, cash, value?.minus(cash), value, value?.minus(initial),
        null, status, Instant.EPOCH, emptyList())
}

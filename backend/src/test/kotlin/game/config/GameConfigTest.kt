package com.am24.game.config

import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GameConfigTest {
    private fun assertDistribution(values: Collection<BigDecimal>) {
        assertTrue(values.all { it in BigDecimal.ZERO..BigDecimal.ONE })
        assertEquals(0, values.sumOf { it }.compareTo(BigDecimal.ONE))
    }

    @Test
    fun difficultyCoversEveryPlayableDayExactlyOnce() {
        val expected = listOf(
            DifficultyStage.BEGINNER, DifficultyStage.INVESTOR, DifficultyStage.TRADER,
            DifficultyStage.EXPERT, DifficultyStage.SURVIVOR,
        )
        for (day in 1..60) assertEquals(expected[(day - 1) / 12], DifficultyConfig.forDay(day))
        for (day in listOf(0, 61)) assertFailsWith<IllegalArgumentException> { DifficultyConfig.forDay(day) }
    }

    @Test
    fun trendAndTargetDistributionsAreComplete() {
        assertEquals(MarketTrend.entries.toSet(), MarketConfig.globalTrendRates.keys)
        assertTrue(MarketConfig.globalTrendRates.values.none { it.isEmpty() })
        assertEquals(RiskLevel.entries.toSet(), MarketConfig.volatilityAmplitude.keys)
        for (stage in DifficultyStage.entries) {
            assertEquals(MarketConfig.globalTrendRates.keys, stage.trendProbabilities.keys)
            assertDistribution(stage.trendProbabilities.values)
            assertTrue(stage.eventProbability in BigDecimal.ZERO..BigDecimal.ONE)
            assertTrue(stage.negativeEventProbability in BigDecimal.ZERO..BigDecimal.ONE)
        }
        assertEquals(EventTarget.entries.toSet(), EventConfig.targetWeights.keys)
        assertDistribution(EventConfig.targetWeights.values)
        assertEquals(listOf(1, 3, 6), RiskLevel.entries.map { EventConfig.bankruptcyTargetWeights.getValue(it) })
    }

    @Test
    fun eventRestrictionsAndEffectsMatchTemplates() {
        assertEquals(8, EventConfig.templates.size)
        for (event in EventConfig.templates) {
            assertTrue((event.cashLossUsd == null) xor (event.effectRate == null))
            assertFalse((event.cashLossUsd ?: requireNotNull(event.effectRate)).isEmpty())
        }
        assertFalse(EventConfig.isEligible(EventTemplate.MARKET_CRASH, 12, 0))
        assertTrue(EventConfig.isEligible(EventTemplate.MARKET_CRASH, 13, 0))
        assertFalse(EventConfig.isEligible(EventTemplate.BANKRUPTCY, 24, 0))
        assertTrue(EventConfig.isEligible(EventTemplate.BANKRUPTCY, 25, 2))
        assertFalse(EventConfig.isEligible(EventTemplate.BANKRUPTCY, 25, 3))
        assertTrue(EventConfig.isEligible(EventTemplate.COMPANY_SUCCESS, 25, 3))
        assertEquals(
            setOf(EventTemplate.MARKET_CRASH, EventTemplate.SECTOR_CRISIS, EventTemplate.CORPORATE_SCANDAL),
            EventConfig.templates.filter { it.scalesWithDifficulty }.toSet(),
        )
    }

    @Test
    fun eachStartupCategoryCoversAllSectorsAndOutcomes() {
        assertEquals(15, StartupConfig.templates.size)
        assertEquals(3, StartupConfig.categories.size)
        for (category in StartupConfig.categories) {
            val templates = StartupConfig.templates.filter { it.category == category }
            assertEquals(Sector.entries.toSet(), templates.map { it.sector }.toSet())
            assertTrue(category.firstDay + category.termDays <= StartupConfig.LAST_MATURITY_DAY)
            assertDistribution(listOf(category.success, category.partialLoss, category.failure).map { it.probability })
            assertTrue(category.success.payoutMultiplier > BigDecimal.ONE)
            assertTrue(category.partialLoss.payoutMultiplier > BigDecimal.ZERO)
            assertTrue(category.partialLoss.payoutMultiplier < BigDecimal.ONE)
            assertEquals(0, category.failure.payoutMultiplier.signum())
        }
    }

    @Test
    fun financialLimitsUseSchemaPrecision() {
        assertEquals(2, GameConfig.USD_SCALE)
        assertEquals(6, GameConfig.QUANTITY_SCALE)
        assertEquals(8, GameConfig.WAC_SCALE)
        assertEquals(BigDecimal("0.0025"), GameConfig.commissionRate)
        assertTrue(GameConfig.earlyDefeatMaximumUsd < GameConfig.initialCapitalUsd)
        assertTrue(GameConfig.initialCapitalUsd < GameConfig.finalVictoryMinimumUsd)
        assertEquals(BigDecimal.ONE.movePointLeft(GameConfig.USD_SCALE), MarketConfig.minimumActivePriceUsd)
        assertTrue(StartupConfig.minimumInvestmentUsd < StartupConfig.maximumInvestmentUsd)
    }
}

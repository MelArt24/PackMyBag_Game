package com.am24.game.events

import com.am24.game.config.*
import com.am24.game.config.EventTemplate.*
import com.am24.game.market.*
import java.math.BigDecimal
import kotlin.test.*

class RandomEventEngineTest {
    private val trend = Trend(BigDecimal.ZERO, 3)
    private val low = AssetState(BigDecimal("100.00"), RiskLevel.LOW, trend, Sector.ENERGY)
    private val dead = low.copy(status = AssetStatus.BANKRUPT, price = BigDecimal("0.00"))
    private val market = MarketState(GlobalTrend(MarketTrend.BULL, trend), mapOf(
        "A" to low, "B" to low.copy(risk = RiskLevel.MEDIUM),
        "C" to low.copy(risk = RiskLevel.HIGH, sector = Sector.FINANCE), "D" to dead,
    ))
    private fun generate(seed: Long, day: Int = 49, state: MarketState = market, cash: String = "1000.00") =
        RandomEventEngine.generate(seed, day, state, cash.toBigDecimal())

    @Test fun independentOfAssetOrderMarketDrawsAndCashForTargeting() {
        val reversed = market.copy(assets = market.assets.toList().reversed().toMap())
        for (seed in 0L..200L) {
            val event = generate(seed)
            MarketSimulationEngine.resolve(seed, 49, market)
            assertEquals(event, generate(seed, state = reversed))
            if (event?.type != UNEXPECTED_EXPENSES) assertEquals(event, generate(seed, cash = "0.00"))
        }
    }

    @Test fun completedDayControlsProbabilityPolarityEligibilityAndScaledRates() {
        val seen = mutableSetOf<EventTemplate>()
        for (day in listOf(1, 12, 13, 24, 25, 36, 37, 48, 49, 60)) {
            val stage = DifficultyConfig.forDay(day)
            for (seed in 0L..600L) {
                val draws = MarketRandom(seed, day, Mechanic.EVENT)
                val event = generate(seed, day)
                assertEquals(draws.probability() < stage.eventProbability, event != null)
                if (event == null) continue
                seen.add(event.type)
                assertEquals(draws.probability() < stage.negativeEventProbability, event.type.isNegative)
                assertTrue(day >= event.type.firstDay)
                val modifiers = event.modifiers(market)
                assertFalse("D" in modifiers)
                when (event.type) {
                    UNEXPECTED_EXPENSES -> {
                        assertTrue(assertNotNull(event.cashLossUsd) in BigDecimal("200")..BigDecimal("500"))
                        assertNull(event.effectRate)
                        assertTrue(modifiers.isEmpty())
                    }
                    BANKRUPTCY -> {
                        assertEquals(BigDecimal("-1.00000000"), event.effectRate)
                        assertTrue(modifiers.isEmpty())
                    }
                    else -> {
                        val range = assertNotNull(event.type.effectRate)
                        val factor = if (event.type.isNegative) stage.negativeEffectMultiplier else BigDecimal.ONE
                        val rate = assertNotNull(event.effectRate)
                        assertTrue(rate in (range.start * factor)..(range.endInclusive * factor))
                        assertEquals(8, rate.scale())
                        assertTrue(modifiers.values.all { it == rate })
                        when (event.type.target) {
                            EventTarget.GLOBAL -> assertEquals(setOf("A", "B", "C"), modifiers.keys)
                            EventTarget.COMPANY -> assertEquals(setOf(assertNotNull(event.ticker)), modifiers.keys)
                            EventTarget.SECTOR -> assertEquals(
                                if (event.sector == Sector.ENERGY) setOf("A", "B") else setOf("C"), modifiers.keys)
                            EventTarget.PERSONAL -> fail()
                        }
                    }
                }
            }
        }
        assertEquals(EventTemplate.entries.toSet(), seen)
    }

    @Test fun negativeScopeAndBankruptcyWeightsUseOneDrawEach() {
        val capped = market.copy(assets = market.assets + mapOf("E" to dead, "F" to dead))
        val targets = mutableSetOf<String>()
        for (seed in 0L..3000L) {
            val event = generate(seed) ?: continue
            if (!event.type.isNegative) continue
            val random = MarketRandom(seed, 49, Mechanic.EVENT)
            repeat(2) { random.probability() }
            val scope = random.probability()
            when {
                scope < BigDecimal("0.15") -> assertEquals(MARKET_CRASH, event.type)
                scope < BigDecimal("0.45") -> assertEquals(SECTOR_CRISIS, event.type)
                scope >= BigDecimal("0.85") -> assertEquals(UNEXPECTED_EXPENSES, event.type)
                random.probability() >= BigDecimal("0.10") -> assertEquals(CORPORATE_SCANDAL, event.type)
                else -> {
                    assertEquals(BANKRUPTCY, event.type)
                    assertEquals(CORPORATE_SCANDAL, generate(seed, state = capped)?.type)
                    val draw = random.probability()
                    val expected = when {
                        draw < BigDecimal("0.10") -> "A"
                        draw < BigDecimal("0.40") -> "B"
                        else -> "C"
                    }
                    assertEquals(expected, event.ticker)
                    targets.add(expected)
                }
            }
        }
        assertEquals(setOf("A", "B", "C"), targets)
    }

    @Test fun expensesUseAvailableCashAndEmptyTargetPoolsTerminate() {
        val seed = (0L..500L).first { generate(it)?.type == UNEXPECTED_EXPENSES }
        for (cash in listOf("0.00", "0.01", "199.99")) {
            assertEquals(cash.toBigDecimal(), generate(seed, cash = cash)?.cashLossUsd)
        }
        val empty = market.copy(assets = mapOf("D" to dead))
        val positive = (0L..500L).first { generate(it)?.type?.isNegative == false }
        assertNull(generate(positive, state = empty))
        assertEquals(UNEXPECTED_EXPENSES, generate(seed, state = empty)?.type)
    }
}

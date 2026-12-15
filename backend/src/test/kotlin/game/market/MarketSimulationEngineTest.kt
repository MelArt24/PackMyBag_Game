package com.am24.game.market

import com.am24.game.config.DifficultyConfig
import com.am24.game.config.MarketConfig
import com.am24.game.config.MarketTrend
import com.am24.game.config.RiskLevel
import com.am24.game.config.Sector
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class MarketSimulationEngineTest {
    private val zero = BigDecimal.ZERO
    private val trend = Trend(zero, 1)
    private val global = GlobalTrend(MarketTrend.SIDEWAYS, trend)
    private val asset = AssetState(BigDecimal("100.00"), RiskLevel.HIGH, trend, Sector.TECHNOLOGY)
    private val state = MarketState(global, mapOf("AAA" to asset, "BBB" to asset))
    private val engine = MarketSimulationEngine

    @Test
    fun `replay is independent of asset order and unrelated draws`() {
        fun replay(seed: Long, start: MarketState) = (1..60).fold(start) { market, day ->
            engine.resolve(seed, day, market)
        }
        val result = replay(42, state)
        assertNotEquals(result, replay(43, state))
        assertEquals(result, replay(42, state.copy(assets = state.assets.toList().reversed().toMap())))
        val single = replay(42, state.copy(assets = state.assets - "BBB"))
        assertEquals(result.assets.getValue("AAA"), single.assets.getValue("AAA"))
        assertEquals(result.global, single.global)
        assertNotEquals(result.assets.getValue("AAA"), result.assets.getValue("BBB"))
    }

    @Test
    fun `sum all rates before rounding half up and apply limits before cents`() {
        val price = MarketPriceCalculator
        assertEquals(BigDecimal("1.01"), price.calculate(BigDecimal.ONE, BigDecimal(".01"),
            BigDecimal("-.02"), BigDecimal(".005"), BigDecimal(".01")))
        assertEquals(BigDecimal("160.00"), price.calculate(asset.price, zero, zero, zero, BigDecimal.ONE))
        assertEquals(BigDecimal("40.00"), price.calculate(asset.price, zero, zero, zero, -BigDecimal.ONE))
        assertEquals(BigDecimal("0.01"), price.calculate(BigDecimal(".01"), zero, zero, zero, -BigDecimal.ONE))
    }

    @Test
    fun `event affects only targeted active asset and bankruptcy persists`() {
        val dead = asset.copy(price = BigDecimal("0.00"), status = AssetStatus.BANKRUPT, trend = Trend(zero, 0))
        val start = state.copy(assets = state.assets + ("CCC" to dead))
        val baseline = engine.resolve(99, 12, start)
        val affected = engine.resolve(99, 12, start, mapOf("AAA" to BigDecimal(".1"), "CCC" to BigDecimal.ONE))
        assertEquals(baseline.assets.getValue("AAA").price + BigDecimal.TEN, affected.assets.getValue("AAA").price)
        assertEquals(baseline.assets["BBB"], affected.assets["BBB"])
        assertEquals(dead, affected.assets["CCC"])
        assertEquals(dead, engine.resolve(99, 13, affected).assets["CCC"])
    }

    @Test
    fun `last trend day is consumed before renewal at new difficulty`() {
        val last = engine.resolve(42, 12, state)
        assertEquals(global.copy(trend = Trend(zero, 0)), last.global)
        assertEquals(Trend(zero, 0), last.assets.getValue("AAA").trend)
        val next = engine.resolve(42, 13, last)
        val generated = MarketTrendGenerator.generate(42, 13)
        assertEquals(generated.copy(trend = generated.trend.consumeDay()), next.global)
        assertEquals(CompanyTrendGenerator.generate(42, 13, "AAA").consumeDay(), next.assets.getValue("AAA").trend)
        assertEquals(global.copy(trend = Trend(zero, 0)), engine.resolve(42, 13, state).global)
    }

    @Test
    fun `global renewal uses weights of the completed day only when expired`() {
        val expired = state.copy(global = global.copy(trend = Trend(zero, 0)))
        for (day in listOf(12, 13, 25, 37, 49)) {
            val weights = DifficultyConfig.forDay(day).trendProbabilities
            val bull = weights.getValue(MarketTrend.BULL)
            val sideways = weights.getValue(MarketTrend.SIDEWAYS)
            for (seed in 1L..100L) {
                val draw = MarketRandom(seed, day, Mechanic.GLOBAL).probability()
                val expected = when {
                    draw < bull -> MarketTrend.BULL
                    draw < bull + sideways -> MarketTrend.SIDEWAYS
                    else -> MarketTrend.BEAR
                }
                assertEquals(expected, engine.resolve(seed, day, expired).global.direction)
                assertEquals(global.direction, engine.resolve(seed, day, state).global.direction)
            }
        }
    }

    @Test
    fun `completed day controls volatility for every risk and difficulty boundary`() {
        for (day in listOf(1, 12, 13, 24, 25, 36, 37, 48, 49, 60)) {
            for (risk in RiskLevel.entries) {
                val limit = MarketConfig.volatilityAmplitude.getValue(risk) *
                    DifficultyConfig.forDay(day).volatilityMultiplier
                val start = MarketState(global, mapOf("AAA" to asset.copy(risk = risk)))
                val moves = (1L..200L).map { seed ->
                    val close = engine.resolve(seed, day, start).assets.getValue("AAA").price
                    (close - asset.price).movePointLeft(2)
                }
                assertTrue(moves.all { it in -limit..limit })
                assertTrue(moves.max() > limit * BigDecimal(".9"))
                assertTrue(moves.min() < -limit * BigDecimal(".9"))
            }
        }
    }
}

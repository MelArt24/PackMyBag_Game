package com.am24.simulation

import com.am24.game.config.GameConfig
import com.am24.game.config.MarketConfig
import com.am24.game.config.MarketTrend
import kotlinx.coroutines.runBlocking
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SimulationServiceTest {
    @Test
    fun `creation and lookup are scoped to the owner and duplicates preserve the run`() = runBlocking {
        val owner = UUID.randomUUID()
        val games = mutableMapOf<UUID, Simulation>()
        val service = SimulationService(games::get, { user, seed ->
            if (user in games) null else {
                val trend = MarketInitializer(seed()).global(1)
                Simulation(UUID.randomUUID(), GameConfig.initialCapitalUsd, GameConfig.initialCapitalUsd,
                    1, "ACTIVE", trend.direction).also { games[user] = it }
            }
        }, { 42L })
        assertNull(service.findActive(owner))
        val game = requireNotNull(service.create(owner))
        assertEquals(MarketInitializer(42).global(1).direction, game.marketTrend)
        assertNull(service.create(owner))
        assertEquals(game, service.findActive(owner))
        assertNull(service.findActive(UUID.randomUUID()))
    }

    @Test
    fun `day one trends are deterministic and respect beginner weights and limits`() {
        val counts = mutableMapOf<MarketTrend, Int>()
        repeat(1000) { seed ->
            val market = MarketInitializer(seed.toLong())
            val replay = MarketInitializer(seed.toLong())
            val global = market.global(1)
            assertEquals(global, replay.global(1))
            counts.merge(global.direction, 1, Int::plus)
            assertTrue(global.trend.rate in MarketConfig.globalTrendRates.getValue(global.direction))
            assertTrue(global.trend.days in MarketConfig.globalTrendDays)
            repeat(20) {
                val company = market.company("TEST$it")
                assertEquals(company, replay.company("TEST$it"))
                assertTrue(company.rate in MarketConfig.companyTrendRates)
                assertTrue(company.days in MarketConfig.companyTrendDays)
            }
        }
        assertTrue(counts.getValue(MarketTrend.BULL) in 550..650)
        assertTrue(counts.getValue(MarketTrend.SIDEWAYS) in 200..300)
        assertTrue(counts.getValue(MarketTrend.BEAR) in 100..200)
    }
}

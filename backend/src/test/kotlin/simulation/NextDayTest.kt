package com.am24.simulation

import com.am24.portfolio.ClosingEquity
import com.am24.game.config.MarketTrend
import com.am24.game.config.RiskLevel
import com.am24.game.market.*
import java.math.BigDecimal
import java.util.UUID
import kotlin.test.*

class NextDayTest {
    private val owner = UUID.randomUUID()
    private val game = UUID.randomUUID()
    private val key = UUID.randomUUID()
    private val trend = Trend(BigDecimal("0.01"), 2)
    private var run = LockedSimulation(owner, true, BigDecimal.TEN, 12, 23L, GlobalTrend(MarketTrend.BULL, trend))
    private var state = MarketState(run.global, mapOf("ABC" to AssetState(BigDecimal.TEN, RiskLevel.LOW, trend)))
    private var saved: DailyReport? = null
    private val tx = object : DayTransaction {
        override fun lock() = run
        override fun report(request: UUID) = saved?.takeIf { it.clientRequestId == request.toString() }
        override fun market(run: LockedSimulation) = state
        override fun closeMarket(state: MarketState, owner: UUID, day: Int): ClosingEquity {
            this@NextDayTest.state = state
            return ClosingEquity(BigDecimal("99.00"), BigDecimal("-1.00"))
        }
        override fun save(report: DailyReport) {
            run = run.copy(day = report.currentDay)
            saved = report
        }
    }

    private fun reject(code: String, day: Int, user: UUID = owner, request: UUID = key) {
        val before = Triple(run, state, saved)
        assertEquals(code, assertFailsWith<GameError> { tx.advance(user, game, request, day) }.code)
        assertEquals(before, Triple(run, state, saved))
    }

    @Test fun completedDayControlsDifficultyAndPrices() {
        val expected = MarketSimulationEngine.resolve(run.seed, 12, state)
        val report = tx.advance(owner, game, key, 12)
        assertEquals(expected, state)
        assertEquals(13, run.day)
        assertEquals("99.00", report.equityUsd)
        assertEquals("-1.00", report.equityChangeUsd)
        assertEquals("BEGINNER", report.completedDifficulty)
        assertEquals("INVESTOR", tx.advance(owner, game, UUID.randomUUID(), 13).completedDifficulty)
    }

    @Test fun ownershipPrecedesReplayAndReplayPrecedesStatus() {
        val first = tx.advance(owner, game, key, 12)
        reject("STALE_DAY", 12, request = UUID.randomUUID())
        reject("REQUEST_ID_REUSED", 13)
        run = run.copy(active = false)
        reject("GAME_NOT_FOUND", 12, UUID.randomUUID())
        reject("GAME_INACTIVE", 13, request = UUID.randomUUID())
        assertSame(first, tx.advance(owner, game, key, 12))
    }

    @Test fun lastPlayableTransitionStopsAtSixty() {
        run = run.copy(day = 59)
        assertEquals(60, tx.advance(owner, game, key, 59).currentDay)
        reject("RESOLUTION_PENDING", 60, request = UUID.randomUUID())
        assertEquals(60, tx.advance(owner, game, key, 59).currentDay)
    }
}

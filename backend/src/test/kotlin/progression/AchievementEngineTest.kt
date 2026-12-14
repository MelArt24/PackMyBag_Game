package com.am24.progression

import com.am24.portfolio.ValuationStatus
import com.am24.progression.AchievementCode.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset.UTC
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AchievementEngineTest {
    private val user = UUID.randomUUID()
    private val now = Instant.parse("2026-12-09T12:00:00Z")
    private val store = FakeStore()
    private var active = valuation("100") to now
    private val engine = AchievementEngine(store, { active },
        Clock.fixed(now, UTC))

    @Test
    fun firstSimulationAwardsOnlyOnceAndProgressSurvivesReplacement() = runBlocking {
        engine.simulationCreated(user)
        engine.simulationCreated(user)
        assertEquals(20, engine.refresh(user).progress.totalXp)

        active = valuation("100", ValuationStatus.UNAVAILABLE) to now.minus(Duration.ofDays(7))
        assertEquals(120, engine.refresh(user).progress.totalXp)
        active = valuation("100", ValuationStatus.UNAVAILABLE) to now
        assertEquals(120, engine.refresh(user).progress.totalXp)
        assertEquals(setOf(ACCOUNT_OPENED.name, PATIENT_INVESTOR.name), store.unlockedCodes())
    }

    @Test
    fun refreshRecoversAccountHistoryAndMultiplePerformanceThresholds() = runBlocking {
        store.runs = listOf(listOf("BUY") + List(23) { "SELL" }, List(26) { "BUY" })
        active = valuation("125") to now
        val refreshed = engine.refresh(user)
        assertEquals(1270, refreshed.progress.totalXp)
        assertEquals(8, refreshed.unlockedAchievements)
        engine.tradeCommitted(user)
        assertEquals(1270, engine.refresh(user).progress.totalXp)
    }

    @Test
    fun snapshotChecksDurationWithoutQuotesAndUsesOnlyCompleteValuations() = runBlocking {
        val startedAt = now.minus(Duration.ofDays(30))
        engine.snapshotCaptured(user, startedAt, valuation("125", ValuationStatus.STALE_QUOTES).copy(valuedAt = now))
        assertEquals(setOf(PATIENT_INVESTOR.name, LONG_TERM_INVESTOR.name), store.unlockedCodes())
        engine.snapshotCaptured(user, startedAt, valuation("125").copy(valuedAt = now))
        assertEquals(1200, store.readProgression(user).progress.totalXp)
    }

    @Test
    fun failedAwardSurfacesToExplicitRefreshAndCanBeRecovered() = runBlocking {
        store.runs = listOf(listOf("BUY", "SELL"))
        store.failBeforeCommit = true
        assertFailsWith<IllegalStateException> { engine.refresh(user) }
        assertEquals(0, store.readProgression(user).progress.totalXp)
        assertTrue(store.unlockedCodes().isEmpty())
        store.failBeforeCommit = false
        assertEquals(120, engine.refresh(user).progress.totalXp)
    }

    @Test
    fun concurrentRefreshesAwardEachCodeOnce() = runBlocking {
        store.runs = listOf(listOf("BUY", "SELL"))
        val results = List(8) { async(Dispatchers.Default) { engine.refresh(user) } }.awaitAll()
        assertTrue(results.all { it.progress.totalXp == 120 })
        assertEquals(setOf(ACCOUNT_OPENED.name, FIRST_STEPS.name, FIRST_SALE.name), store.unlockedCodes())
    }

    private class FakeStore : ProgressionStore {
        var runs: List<List<String>> = emptyList()
        var inactive: Set<AchievementCode> = emptySet()
        var failBeforeCommit = false
        private val unlocked = mutableMapOf<AchievementCode, Achievement>()
        private var totalXp = 0

        override fun readActivity(userId: UUID): AccountActivity {
            val sides = runs.flatten()
            return AccountActivity(runs.isNotEmpty(), sides.count { it == "BUY" }, sides.count { it == "SELL" })
        }

        @Synchronized
        override fun readProgression(userId: UUID) =
            AccountProgression(userId, "Investor", "investor@example.test", Instant.EPOCH,
                calculateLevelProgress(totalXp), unlocked.values.toList())

        override suspend fun unlock(userId: UUID, candidates: Set<AchievementCode>): List<Achievement> = synchronized(this) {
            val new = (candidates - inactive - unlocked.keys).associateWith { code ->
                val xp = when (code) {
                    ACCOUNT_OPENED, LONG_VIEW -> 20
                    FIRST_STEPS, FIRST_SALE, REALITY_CHECK -> 50
                    ACTIVE_TRADER, DIVERSIFIED, INTO_THE_GREEN, PATIENT_INVESTOR -> 100
                    PORTFOLIO_BUILDER, BULL_RIDER -> 200
                    MARKET_VETERAN -> 250
                    LONG_TERM_INVESTOR -> 300
                    MARKET_MASTER -> 500
                }
                Achievement(code.name, code.name, "", xp, code.name, null, Instant.EPOCH)
            }
            check(!failBeforeCommit) { "Injected commit failure" }
            unlocked.putAll(new)
            totalXp += new.values.sumOf { it.xpReward }
            new.values.toList()
        }

        fun unlockedCodes() = unlocked.values.map { it.code }.toSet()
    }
}

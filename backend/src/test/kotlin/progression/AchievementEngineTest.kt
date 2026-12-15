package com.am24.progression

import com.am24.progression.AchievementCode.*
import com.am24.simulation.FinalStatus.*
import java.time.Instant
import kotlin.test.*

class AchievementEngineTest {
    private val equity = "10000.00".toBigDecimal()
    private val unlocked = mutableSetOf<AchievementCode>()
    private var xp = 0
    private val engine = AchievementEngine { candidates, completionXp ->
        val awards = candidates.filter(unlocked::add).map { code ->
            val reward = when (code) {
                TRADER, SUCCESSFUL_VENTURE -> 30
                SURVIVOR, GAME_COMPLETED -> 50
                FIRST_VICTORY -> 100
                else -> 20
            }
            Achievement(code.name, code.name, "", reward, "", null, Instant.EPOCH)
        }
        progressionAward(xp, awards, completionXp).also { xp = it.totalXp }
    }

    @Test
    fun allTenAchievementsAndLevelsPersistAcrossRuns() {
        assertEquals(20, engine.gameCreated().gainedXp)
        assertEquals(0, engine.trade(equity, boughtShares = false).gainedXp)
        assertEquals(20, engine.trade(equity, boughtShares = true).gainedXp)
        assertEquals(0, engine.trade(equity, boughtShares = true).gainedXp)
        assertEquals(20, engine.trade("10500.00".toBigDecimal(), boughtShares = false).gainedXp)
        assertEquals(20, engine.startupInvestment(equity).gainedXp)
        val milestone = engine.dayClosed(24, equity, false, null, 0)
        assertEquals(1, milestone.previousLevel)
        assertEquals(2, milestone.level)
        assertEquals(110, milestone.totalXp)
        assertEquals(50, engine.dayClosed(48, equity, false, null, 0).gainedXp)
        assertEquals(50, engine.dayClosed(49, "9000.00".toBigDecimal(), true, null, 0).gainedXp)
        assertEquals(250, engine.dayClosed(60, equity, false, WON, 100).gainedXp)
        assertEquals(AchievementCode.entries.toSet(), unlocked)
        assertEquals(460, xp)

        val newRun = engine.gameCreated()
        assertEquals(0, newRun.gainedXp)
        assertTrue(newRun.newlyUnlockedAchievements.isEmpty())
        assertEquals(3, newRun.previousLevel)
        assertEquals(460, newRun.totalXp)
        assertEquals(30, engine.dayClosed(60, equity, false, LOST, 30).gainedXp)
    }

    @Test
    fun earlyDefeatDoesNotUnlockNextDayOrCompletion() {
        val result = engine.dayClosed(24, "100.00".toBigDecimal(), false, LOST, 0)
        assertEquals(listOf(FIRST_LOSS.name), result.newlyUnlockedAchievements.map { it.code })
        assertEquals(20, result.gainedXp)
    }
}

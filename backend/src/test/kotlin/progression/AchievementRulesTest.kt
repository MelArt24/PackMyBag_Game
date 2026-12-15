package com.am24.progression

import com.am24.progression.AchievementCode.*
import com.am24.simulation.FinalStatus.*
import kotlin.test.*

class AchievementRulesTest {
    @Test
    fun equityThresholdsAreInclusive() {
        assertEquals(setOf(FIRST_PROFIT), AchievementRules.equity("10500.00".toBigDecimal()))
        assertEquals(setOf(FIRST_LOSS), AchievementRules.equity("9000.00".toBigDecimal()))
        for (equity in listOf("10499.99", "9000.01")) {
            assertTrue(AchievementRules.equity(equity.toBigDecimal()).isEmpty())
        }
    }

    @Test
    fun milestonesMatchTheDayBeingEntered() {
        assertEquals(setOf(TRADER), AchievementRules.enteringDay(25))
        assertEquals(setOf(SURVIVOR), AchievementRules.enteringDay(49))
        for (day in listOf(24, 26, 48, 50)) assertTrue(AchievementRules.enteringDay(day).isEmpty())
    }

    @Test
    fun completionRequiresClosingDaySixtyForLossXp() {
        assertEquals(100, completionXp(WON, 60, true))
        assertEquals(30, completionXp(LOST, 60, true))
        assertEquals(0, completionXp(LOST, 60, false))
        assertEquals(0, completionXp(LOST, 59, true))
        assertEquals(setOf(GAME_COMPLETED, FIRST_VICTORY), AchievementRules.completion(WON, true))
        assertEquals(setOf(GAME_COMPLETED), AchievementRules.completion(LOST, true))
        assertTrue(AchievementRules.completion(LOST, false).isEmpty())
    }
}

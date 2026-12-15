package com.am24.packmybag.audio

import com.am24.packmybag.data.game.AchievementUnlock
import com.am24.packmybag.data.game.DailyReport
import com.am24.packmybag.data.game.GameResult
import com.am24.packmybag.data.game.ProgressionAward
import java.math.BigDecimal.ZERO
import org.junit.Assert.*
import org.junit.Test

class GameAudioTest {
    private val report = DailyReport("game", "request", 12, 13, "BEGINNER", "BEAR")
    private val award = ProgressionAward(
        listOf(AchievementUnlock("TRADER", "Trader", "", 20, "trade", null, "2026-01-01T00:00:00Z")),
        gainedXp = 20, previousLevel = 1, level = 1, totalXp = 20,
    )
    private val result = GameResult("WON", ZERO, ZERO, ZERO, ZERO, ZERO, 12, 0, 0)

    @Test
    fun finalResultTakesPriorityOverStageAchievementAndEquity() {
        val finalDay = report.copy(
            gameResult = result,
            difficultyChanged = true,
            progression = award,
            equityChangeUsd = "-10.00".toBigDecimal(),
        )
        assertEquals(GameSound.Positive, finalDay.sound())
        assertEquals(GameSound.Negative, finalDay.copy(gameResult = result.copy(status = "LOST")).sound())
    }

    @Test
    fun stageAndNewAchievementOverrideDailyEquity() {
        val downDay = report.copy(equityChangeUsd = "-10.00".toBigDecimal())
        assertEquals(GameSound.Achievement, downDay.copy(difficultyChanged = true).sound())
        assertEquals(GameSound.Achievement, downDay.copy(progression = award).sound())
        val xpOnly = award.copy(newlyUnlockedAchievements = emptyList())
        assertEquals(GameSound.Negative, downDay.copy(progression = xpOnly).sound())
    }

    @Test
    fun equityCueRequiresANonzeroConfirmedChange() {
        assertNull(report.sound())
        assertNull(report.copy(equityChangeUsd = "0.00".toBigDecimal()).sound())
        assertEquals(GameSound.Positive, report.copy(equityChangeUsd = "0.01".toBigDecimal()).sound())
        assertEquals(GameSound.Negative, report.copy(equityChangeUsd = "-0.01".toBigDecimal()).sound())
    }

    @Test
    fun replayCannotConfirmTheSameOperationTwice() {
        val plays = mutableListOf<List<GameSound>>()
        val first = OperationSound { plays += it }
        first.confirm(GameSound.Transaction, GameSound.Achievement)
        first.confirm(GameSound.Transaction, GameSound.Achievement)
        val next = OperationSound { plays += it }
        next.confirm(GameSound.Transaction)
        assertEquals(
            listOf(listOf(GameSound.Transaction, GameSound.Achievement), listOf(GameSound.Transaction)),
            plays,
        )
    }

    @Test
    fun enablingSoundDoesNotReplayAConfirmationReceivedWhileMuted() {
        val settings = SoundEffectsSettings(false) {}
        val plays = mutableListOf<List<GameSound>>()
        val audio = OperationSound { if (settings.enabled.value) plays += it }
        audio.confirm(GameSound.Positive)
        settings.setEnabled(true)
        audio.confirm(GameSound.Positive)
        assertTrue(plays.isEmpty())
    }

    @Test
    fun settingsDefaultToEnabledAndRestoreTheLastSavedValue() {
        var saved: Boolean? = null
        val settings = SoundEffectsSettings(saved) { saved = it }
        assertTrue(settings.enabled.value)
        settings.setEnabled(false)
        assertFalse(settings.enabled.value)
        assertEquals(false, saved)
        val recreated = SoundEffectsSettings(saved) { saved = it }
        assertFalse(recreated.enabled.value)
        recreated.setEnabled(true)
        assertTrue(recreated.enabled.value)
        assertEquals(true, saved)
    }
}

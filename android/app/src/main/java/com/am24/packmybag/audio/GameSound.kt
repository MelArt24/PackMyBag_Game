package com.am24.packmybag.audio

import com.am24.packmybag.data.game.DailyReport
import com.am24.packmybag.data.game.ProgressionAward

internal enum class GameSound { Transaction, Positive, Negative, Achievement }

internal val ProgressionAward?.hasNewAchievements: Boolean
    get() = this?.newlyUnlockedAchievements?.isNotEmpty() == true

internal fun DailyReport.sound(): GameSound? {
    gameResult?.let { return if (it.status == "WON") GameSound.Positive else GameSound.Negative }
    if (difficultyChanged == true) return GameSound.Achievement
    if (progression.hasNewAchievements) return GameSound.Achievement
    return when (equityChangeUsd?.signum()) {
        1 -> GameSound.Positive
        -1 -> GameSound.Negative
        else -> null
    }
}

// Owned by the operation closure, including any retry with the same request ID.
internal class OperationSound(private val play: (List<GameSound>) -> Unit) {
    private var confirmed = false

    fun confirm(vararg sounds: GameSound?) {
        if (confirmed) return
        confirmed = true
        val cues = sounds.filterNotNull()
        if (cues.isNotEmpty()) play(cues)
    }
}

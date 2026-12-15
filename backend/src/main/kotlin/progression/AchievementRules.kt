package com.am24.progression

import com.am24.game.config.GameConfig
import com.am24.game.config.ProgressionConfig
import com.am24.simulation.FinalStatus
import java.math.BigDecimal

internal enum class AchievementCode {
    NEW_BEGINNING, FIRST_INVESTMENT, FIRST_PROFIT, FIRST_LOSS, TRADER, SURVIVOR,
    VENTURE_CAPITALIST, SUCCESSFUL_VENTURE, GAME_COMPLETED, FIRST_VICTORY,
}

internal object AchievementRules {
    fun equity(value: BigDecimal): Set<AchievementCode> = buildSet {
        if (value >= ProgressionConfig.firstProfitEquityUsd) add(AchievementCode.FIRST_PROFIT)
        if (value <= ProgressionConfig.firstLossEquityUsd) add(AchievementCode.FIRST_LOSS)
    }

    fun enteringDay(day: Int): Set<AchievementCode> = when (day) {
        ProgressionConfig.TRADER_DAY -> setOf(AchievementCode.TRADER)
        ProgressionConfig.SURVIVOR_DAY -> setOf(AchievementCode.SURVIVOR)
        else -> emptySet()
    }

    fun completion(status: FinalStatus?, completedFullLength: Boolean): Set<AchievementCode> = buildSet {
        if (completedFullLength) add(AchievementCode.GAME_COMPLETED)
        if (status == FinalStatus.WON) add(AchievementCode.FIRST_VICTORY)
    }
}

internal fun completionXp(status: FinalStatus, day: Int, dayResolved: Boolean): Int = when {
    status == FinalStatus.WON -> ProgressionConfig.VICTORY_XP
    dayResolved && day == GameConfig.DURATION_DAYS -> ProgressionConfig.FULL_LENGTH_LOSS_XP
    else -> ProgressionConfig.EARLY_LOSS_XP
}

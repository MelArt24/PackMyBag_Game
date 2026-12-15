package com.am24.progression

import com.am24.game.config.GameConfig
import com.am24.simulation.FinalStatus
import java.math.BigDecimal
import java.sql.Connection
import java.util.UUID

internal class AchievementEngine(
    private val award: (Set<AchievementCode>, Int) -> ProgressionAward,
) {
    constructor(connection: Connection, owner: UUID) : this({ candidates, completionXp ->
        connection.awardProgression(owner, candidates, completionXp)
    })

    fun gameCreated() = award(setOf(AchievementCode.NEW_BEGINNING), 0)

    fun trade(equity: BigDecimal, boughtShares: Boolean) = award(
        AchievementRules.equity(equity) +
            if (boughtShares) setOf(AchievementCode.FIRST_INVESTMENT) else emptySet(),
        0,
    )

    fun startupInvestment(equity: BigDecimal) = award(
        AchievementRules.equity(equity) + AchievementCode.VENTURE_CAPITALIST, 0,
    )

    fun dayClosed(
        day: Int, equity: BigDecimal, successfulVenture: Boolean, status: FinalStatus?, completionXp: Int,
    ) = award(
        AchievementRules.equity(equity) +
            (if (status == null) AchievementRules.enteringDay(day + 1) else emptySet()) +
            (if (successfulVenture) setOf(AchievementCode.SUCCESSFUL_VENTURE) else emptySet()) +
            AchievementRules.completion(status, day == GameConfig.DURATION_DAYS && status != null),
        completionXp,
    )
}

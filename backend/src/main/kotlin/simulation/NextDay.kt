package com.am24.simulation

import com.am24.portfolio.ClosingEquity
import com.am24.game.config.DifficultyConfig
import com.am24.game.config.GameConfig
import com.am24.game.market.MarketSimulationEngine
import com.am24.game.market.MarketState
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
internal data class DailyReport(
    val gameId: String,
    val clientRequestId: String,
    val completedDay: Int,
    val currentDay: Int,
    val completedDifficulty: String,
    val marketTrend: String,
    val equityUsd: String? = null,
    val equityChangeUsd: String? = null,
)

internal class GameError(val code: String) : RuntimeException(code)

internal interface DayTransaction {
    fun lock(): LockedSimulation?
    fun report(request: UUID): DailyReport?
    fun market(run: LockedSimulation): MarketState
    fun closeMarket(state: MarketState, owner: UUID, day: Int): ClosingEquity
    fun save(report: DailyReport)
}

internal fun DayTransaction.advance(owner: UUID, game: UUID, request: UUID, expectedDay: Int): DailyReport {
    val run = lock()?.takeIf { it.userId == owner } ?: throw GameError("GAME_NOT_FOUND")
    report(request)?.let {
        if (it.completedDay != expectedDay) throw GameError("REQUEST_ID_REUSED")
        return it
    }
    if (!run.active) throw GameError("GAME_INACTIVE")
    if (run.day != expectedDay) throw GameError("STALE_DAY")
    if (run.day >= GameConfig.DURATION_DAYS) throw GameError("RESOLUTION_PENDING")

    val closing = MarketSimulationEngine.resolve(run.seed, run.day, market(run))
    val equity = closeMarket(closing, owner, run.day)
    val result = DailyReport(game.toString(), request.toString(), run.day, run.day + 1,
        DifficultyConfig.forDay(run.day).name, closing.global.direction.name,
        equity.value.toPlainString(), equity.change?.toPlainString())
    save(result)
    return result
}

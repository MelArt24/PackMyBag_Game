package com.am24.simulation

import com.am24.game.config.DifficultyConfig
import com.am24.game.config.EventTemplate
import com.am24.game.events.GameEvent
import com.am24.game.events.RandomEventEngine
import com.am24.game.market.MarketSimulationEngine
import com.am24.game.market.MarketState
import com.am24.portfolio.ClosingEquity
import com.am24.progression.ProgressionAward
import com.am24.ventures.*
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import java.math.BigDecimal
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
    val currentDifficulty: String? = null,
    val difficultyChanged: Boolean? = null,
    val event: EventReport? = null,
    val startupOutcomes: List<CompletedInvestment> = emptyList(),
    val gameResult: GameResult? = null,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val progression: ProgressionAward? = null,
)

@Serializable
internal data class EventReport(
    val eventType: String,
    val targetTicker: String?,
    val targetSector: String?,
    val effectRate: String?,
    val cashLossUsd: String?,
)

internal class GameError(val code: String) : RuntimeException(code)

internal data class DayClose(val market: MarketState, val cash: BigDecimal, val event: GameEvent?)

internal interface DayTransaction {
    val ventures: VentureStore
    fun lock(): LockedSimulation?
    fun report(request: UUID): DailyReport?
    fun market(run: LockedSimulation): MarketState
    fun closeMarket(close: DayClose, run: LockedSimulation): ClosingEquity
    fun finish(run: LockedSimulation, status: FinalStatus, equity: BigDecimal): GameResult
    fun award(run: LockedSimulation, equity: BigDecimal, successfulVenture: Boolean,
              status: FinalStatus?, completionXp: Int): ProgressionAward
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

    val current = market(run)
    val event = RandomEventEngine.generate(run.seed, run.day, current, run.cashBalanceUsd)
    val closing = MarketSimulationEngine.resolve(
        run.seed, run.day, current, event?.modifiers(current).orEmpty(),
        bankruptcy = event?.takeIf { it.type == EventTemplate.BANKRUPTCY }?.ticker,
    )
    val offers = ventures.offers()
    var cash = run.cashBalanceUsd - (event?.cashLossUsd ?: BigDecimal.ZERO)
    val outcomes = offers.mapNotNull { offer ->
        val resolved = offer.resolve(run.seed, run.day) ?: return@mapNotNull null
        ventures.complete(resolved)
        cash += requireNotNull(resolved.result).payout
        resolved.completed(offer.template)
    }
    val equity = closeMarket(DayClose(closing, cash, event), run)
    val finalStatus = evaluateGameResult(run.day, equity.value, dayResolved = true)
    val gameResult = finalStatus?.let { finish(run, it, equity.value) }
    val entering = if (gameResult == null) run.day + 1 else run.day
    if (gameResult == null) {
        nextTemplate(run.seed, entering, offers.lastOrNull()?.template)?.let { template ->
            check(offers.none { entering in it.from..it.until })
            ventures.publish(template, entering)
        }
    }
    val progression = award(run, equity.value, outcomes.any { it.outcome == "SUCCESS" },
        finalStatus, gameResult?.completionXp ?: 0)
    val completed = DifficultyConfig.forDay(run.day)
    val next = DifficultyConfig.forDay(entering)
    val result = DailyReport(
        game.toString(), request.toString(), run.day, entering, completed.name,
        closing.global.direction.name, equity.value.toPlainString(), equity.change?.toPlainString(),
        next.name, completed != next,
        event?.let { EventReport(it.type.name, it.ticker, it.sector?.name,
            it.effectRate?.toPlainString(), it.cashLossUsd?.toPlainString()) },
        outcomes, gameResult, progression,
    )
    save(result)
    return result
}

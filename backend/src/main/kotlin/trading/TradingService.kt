package com.am24.trading

import com.am24.progression.evaluateProgressionSafely
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.time.Clock
import java.time.temporal.ChronoUnit
import java.util.UUID

internal class TradingService(
    private val repository: TradingRepository,
    private val clock: Clock = Clock.systemUTC(),
    private val onCommitted: suspend (UUID) -> Unit = {},
) {
    suspend fun execute(userId: UUID, command: TradeCommand): TradeExecution {
        val execution = withContext(Dispatchers.IO) { executeTransaction(userId, command) }
        if (!execution.replayed) evaluateProgressionSafely("trade commit") { onCommitted(userId) }
        return execution
    }

    private suspend fun executeTransaction(userId: UUID, command: TradeCommand): TradeExecution =
        repository.inTransaction {
            val simulation = lockSimulation(command.simulationId)
            if (simulation == null || simulation.userId != userId) fail(TradeFailure.SIMULATION_NOT_FOUND)

            findExecution(command.simulationId, command.clientRequestId)?.let { original ->
                if (original.gameDay != command.expectedDay ||
                    original.assetId != command.assetId || original.side != command.side ||
                    original.quantity.compareTo(command.quantity) != 0
                ) fail(TradeFailure.IDEMPOTENCY_CONFLICT)
                return@inTransaction TradeExecution(original, replayed = true)
            }

            if (!simulation.active) fail(TradeFailure.SIMULATION_INACTIVE)
            if (simulation.day != command.expectedDay) fail(TradeFailure.STALE_DAY)
            val asset = findTradeAsset(command.simulationId, command.assetId) ?: fail(TradeFailure.ASSET_NOT_FOUND)
            if (!asset.active) fail(TradeFailure.ASSET_BANKRUPT)
            val holding = findHolding(command.simulationId, command.assetId)

            val executedAt = clock.instant().truncatedTo(ChronoUnit.MICROS)
            val calculation = calculateTrade(
                command.side, command.quantity, asset.priceUsd, simulation.cashBalanceUsd,
                holding?.quantity ?: BigDecimal.ZERO, holding?.averageCostUsd ?: BigDecimal.ZERO,
            )
            updateCash(command.simulationId, calculation.cashBalanceUsd)
            if (calculation.remainingQuantity.signum() == 0) {
                deleteHolding(command.simulationId, command.assetId)
            } else {
                saveHolding(command, calculation, executedAt)
            }
            val trade = insertExecution(command, calculation.amounts, executedAt)
            checkEarlyDefeat(userId, command.simulationId, simulation.day, calculation.cashBalanceUsd)
            TradeExecution(trade, replayed = false)
        }
    private fun fail(failure: TradeFailure): Nothing = throw TradeValidationException(failure)
}

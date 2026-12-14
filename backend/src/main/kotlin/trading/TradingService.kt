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
    private val currentPrice: TradingTransaction.(UUID, UUID) -> BigDecimal?,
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
                if (original.assetId != command.assetId || original.side != command.side ||
                    original.quantity.compareTo(command.quantity) != 0
                ) fail(TradeFailure.IDEMPOTENCY_CONFLICT)
                return@inTransaction TradeExecution(original, replayed = true)
            }

            if (!simulation.active) fail(TradeFailure.SIMULATION_INACTIVE)
            val asset = findTradeAsset(command.assetId) ?: fail(TradeFailure.ASSET_NOT_FOUND)
            if (asset.typeCode != "STOCK") fail(TradeFailure.UNSUPPORTED_ASSET)

            val quantity = validateQuantity(command.quantity, asset.quantityStep)
            val holding = findHolding(command.simulationId, command.assetId)

            val executedAt = clock.instant().truncatedTo(ChronoUnit.MICROS)
            val price = currentPrice(command.simulationId, command.assetId) ?: fail(TradeFailure.QUOTE_UNAVAILABLE)
            val calculation = calculateTrade(
                command.side, quantity, asset.quantityStep, price, simulation.cashBalanceUsd,
                holding?.quantity ?: BigDecimal.ZERO, holding?.averageCostUsd ?: BigDecimal.ZERO,
            )
            updateCash(command.simulationId, calculation.cashBalanceUsd)
            if (calculation.remainingQuantity.signum() == 0) {
                deleteHolding(command.simulationId, command.assetId)
            } else {
                saveHolding(command, calculation, executedAt)
            }
            TradeExecution(insertExecution(command, calculation.amounts, executedAt), replayed = false)
        }
    private fun fail(failure: TradeFailure): Nothing = throw TradeValidationException(failure)
}

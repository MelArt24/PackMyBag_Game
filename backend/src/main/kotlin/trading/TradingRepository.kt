package com.am24.trading

import com.am24.simulation.lockSimulation
import com.am24.simulation.evaluateGameResult
import com.am24.simulation.finishGame
import com.am24.progression.AchievementEngine
import com.am24.progression.ProgressionAward
import com.am24.progression.completionXp
import kotlinx.serialization.json.Json
import com.am24.portfolio.calculatePortfolio
import com.am24.portfolio.readPortfolio
import kotlinx.coroutines.ensureActive
import java.math.BigDecimal
import java.sql.Connection
import java.sql.ResultSet
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset.UTC
import java.util.UUID
import javax.sql.DataSource
import kotlin.coroutines.coroutineContext

internal class TradingRepository(private val dataSource: DataSource) {
    suspend fun <T> inTransaction(block: TradingTransaction.() -> T): T {
        val context = coroutineContext
        context.ensureActive()
        return dataSource.connection.use { connection ->
            connection.transactionIsolation = Connection.TRANSACTION_READ_COMMITTED
            connection.autoCommit = false
            try {
                val result = TradingTransaction(connection).block()
                context.ensureActive()
                connection.commit()
                result
            } catch (failure: Throwable) {
                try {
                    connection.rollback()
                } catch (rollbackFailure: Throwable) {
                    if (rollbackFailure !== failure) failure.addSuppressed(rollbackFailure)
                }
                throw failure
            }
        }
    }
}

internal data class TradeAsset(val priceUsd: BigDecimal, val active: Boolean)
internal data class TradeHolding(val quantity: BigDecimal, val averageCostUsd: BigDecimal)

internal class TradingTransaction(private val connection: Connection) {
    fun lockSimulation(id: UUID) = connection.lockSimulation(id)

    fun applyProgression(owner: UUID, trade: ExecutedTrade): ProgressionAward {
        val game = trade.simulationId
        val equity = calculatePortfolio(checkNotNull(connection.readPortfolio(owner, game))).equityUsd
        evaluateGameResult(trade.gameDay, equity, dayResolved = false)?.let { status ->
            connection.finishGame(game, status, equity, completionXp(status, trade.gameDay, dayResolved = false))
        }
        val award = AchievementEngine(connection, owner).trade(equity, trade.side == TradeSide.BUY)
        connection.prepareStatement("UPDATE transactions SET progression_data = ?::jsonb WHERE id = ?").use {
            it.setString(1, Json.encodeToString(award))
            it.setObject(2, trade.transactionId)
            check(it.executeUpdate() == 1)
        }
        return award
    }

    fun findTradeAsset(simulationId: UUID, assetId: UUID): TradeAsset? {
        val sql = "SELECT price_usd, status FROM game_asset_states WHERE simulation_id = ? AND asset_id = ?"
        return connection.prepareStatement(sql).use { statement ->
            statement.setObject(1, simulationId)
            statement.setObject(2, assetId)
            statement.executeQuery().use { rows ->
                if (!rows.next()) return null
                TradeAsset(rows.getBigDecimal("price_usd"), rows.getString("status") == "ACTIVE")
            }
        }
    }

    fun findExecution(simulationId: UUID, requestId: UUID): TradeExecution? {
        val sql = """
            SELECT $executionColumns, progression_data FROM transactions
            WHERE simulation_id = ? AND client_request_id = ?
        """.trimIndent()
        return connection.prepareStatement(sql).use { statement ->
            statement.setObject(1, simulationId)
            statement.setObject(2, requestId)
            statement.executeQuery().use { rows ->
                if (!rows.next()) return null
                TradeExecution(rows.readExecution(), replayed = true,
                    progression = rows.getString("progression_data")?.let { Json.decodeFromString<ProgressionAward>(it) })
            }
        }
    }

    fun findHolding(simulationId: UUID, assetId: UUID): TradeHolding? {
        val sql = "SELECT quantity, average_cost_usd FROM holdings WHERE simulation_id = ? AND asset_id = ?"
        return connection.prepareStatement(sql).use { statement ->
            statement.setObject(1, simulationId)
            statement.setObject(2, assetId)
            statement.executeQuery().use { rows ->
                if (!rows.next()) return null
                TradeHolding(rows.getBigDecimal("quantity"), rows.getBigDecimal("average_cost_usd"))
            }
        }
    }

    fun updateCash(simulationId: UUID, cashBalanceUsd: BigDecimal) {
        connection.prepareStatement("UPDATE simulation_runs SET cash_balance_usd = ? WHERE id = ?").use { statement ->
            statement.setBigDecimal(1, cashBalanceUsd)
            statement.setObject(2, simulationId)
            check(statement.executeUpdate() == 1) { "Expected one simulation balance update" }
        }
    }

    fun saveHolding(command: TradeCommand, calculation: TradeCalculation, executedAt: Instant) {
        val sql = """
            INSERT INTO holdings (simulation_id, asset_id, quantity, average_cost_usd, updated_at)
            VALUES (?, ?, ?, ?, ?)
            ON CONFLICT (simulation_id, asset_id) DO UPDATE SET
                quantity = EXCLUDED.quantity,
                average_cost_usd = EXCLUDED.average_cost_usd,
                updated_at = EXCLUDED.updated_at
        """.trimIndent()
        connection.prepareStatement(sql).use { statement ->
            statement.setObject(1, command.simulationId)
            statement.setObject(2, command.assetId)
            statement.setBigDecimal(3, calculation.remainingQuantity)
            statement.setBigDecimal(4, calculation.averageCostUsd)
            statement.setObject(5, executedAt.atOffset(UTC))
            check(statement.executeUpdate() == 1) { "Expected one holding write" }
        }
    }

    fun deleteHolding(simulationId: UUID, assetId: UUID) {
        val sql = "DELETE FROM holdings WHERE simulation_id = ? AND asset_id = ?"
        connection.prepareStatement(sql).use { statement ->
            statement.setObject(1, simulationId)
            statement.setObject(2, assetId)
            check(statement.executeUpdate() == 1) { "Expected one holding deletion" }
        }
    }

    fun insertExecution(command: TradeCommand, amounts: TradeAmounts, executedAt: Instant): ExecutedTrade {
        val sql = """
            INSERT INTO transactions (simulation_id, asset_id, client_request_id, side,
                quantity, unit_price_usd, gross_amount_usd, fee_usd, executed_at, game_day, realized_pnl_usd)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            RETURNING $executionColumns
        """.trimIndent()
        return connection.prepareStatement(sql).use { statement ->
            statement.setObject(1, command.simulationId)
            statement.setObject(2, command.assetId)
            statement.setObject(3, command.clientRequestId)
            statement.setString(4, command.side.name)
            statement.setBigDecimal(5, amounts.quantity)
            statement.setBigDecimal(6, amounts.unitPriceUsd)
            statement.setBigDecimal(7, amounts.grossAmountUsd)
            statement.setBigDecimal(8, amounts.feeUsd)
            statement.setObject(9, executedAt.atOffset(UTC))
            statement.setInt(10, command.expectedDay)
            statement.setBigDecimal(11, amounts.realizedPnlUsd)
            statement.executeQuery().use { rows ->
                check(rows.next()) { "Expected one inserted execution" }
                rows.readExecution()
            }
        }
    }
}

private const val executionColumns =
    "id, client_request_id, simulation_id, asset_id, side, quantity, unit_price_usd, gross_amount_usd, fee_usd, executed_at, game_day, realized_pnl_usd"

internal fun ResultSet.readExecution() = ExecutedTrade(
    transactionId = getObject("id", UUID::class.java),
    clientRequestId = getObject("client_request_id", UUID::class.java),
    simulationId = getObject("simulation_id", UUID::class.java),
    assetId = getObject("asset_id", UUID::class.java),
    side = TradeSide.valueOf(getString("side")),
    quantity = getBigDecimal("quantity"),
    unitPriceUsd = getBigDecimal("unit_price_usd"),
    grossAmountUsd = getBigDecimal("gross_amount_usd"),
    gameDay = getInt("game_day"),
    realizedPnlUsd = getBigDecimal("realized_pnl_usd"),
    feeUsd = getBigDecimal("fee_usd"),
    executedAt = getObject("executed_at", OffsetDateTime::class.java).toInstant(),
)

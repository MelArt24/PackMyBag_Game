package com.am24.simulation

import com.am24.portfolio.capturePortfolio
import com.am24.progression.AchievementEngine
import com.am24.progression.ProgressionAward
import java.math.BigDecimal
import java.sql.Connection
import java.sql.ResultSet
import com.am24.game.config.GameConfig
import com.am24.game.config.MarketTrend
import com.am24.game.market.GlobalTrend
import com.am24.game.market.Trend
import java.util.UUID
import javax.sql.DataSource

internal data class Simulation(
    val id: UUID,
    val initialCashUsd: BigDecimal,
    val cashBalanceUsd: BigDecimal,
    val currentDay: Int,
    val status: String,
    val marketTrend: MarketTrend,
    val progression: ProgressionAward? = null,
)

internal class SimulationRepository(private val dataSource: DataSource) {
    private val columns = "id, initial_cash_usd, cash_balance_usd, current_day, status, market_trend"

    fun findActive(userId: UUID): Simulation? = dataSource.connection.use { connection ->
        connection.prepareStatement(
            "SELECT $columns FROM simulation_runs WHERE user_id = ? AND status = 'ACTIVE'"
        ).use { statement ->
            statement.setObject(1, userId)
            statement.executeQuery().use { it.readSimulation() }
        }
    }

    fun create(userId: UUID, nextSeed: () -> Long): Simulation? =
        dataSource.connection.use { connection ->
            connection.autoCommit = false
            try {
                val seed = nextSeed()
                val market = MarketInitializer(seed)
                val run = connection.insertRun(userId, seed, market.global(day = 1))
                if (run != null) {
                    connection.initializeAssets(run.id, market)
                    connection.capturePortfolio(userId, run.id, 0)
                }
                val created = run?.copy(progression = AchievementEngine(connection, userId).gameCreated())
                connection.commit()
                created
            } catch (failure: Throwable) {
                connection.rollback()
                throw failure
            }
        }

    private fun Connection.insertRun(userId: UUID, seed: Long, global: GlobalTrend): Simulation? {
        val sql = """
            INSERT INTO simulation_runs (user_id, initial_cash_usd, cash_balance_usd, current_day,
                status, seed, market_trend, market_trend_rate, market_trend_days_left)
            VALUES (?, ?, ?, 1, 'ACTIVE', ?, ?, ?, ?)
            ON CONFLICT (user_id) WHERE status = 'ACTIVE' DO NOTHING
            RETURNING $columns
        """.trimIndent()
        return prepareStatement(sql).use { statement ->
            statement.setObject(1, userId)
            statement.setBigDecimal(2, GameConfig.initialCapitalUsd)
            statement.setBigDecimal(3, GameConfig.initialCapitalUsd)
            statement.setLong(4, seed)
            statement.setString(5, global.direction.name)
            statement.setBigDecimal(6, global.trend.rate)
            statement.setInt(7, global.trend.days)
            statement.executeQuery().use { it.readSimulation() }
        }
    }

    private fun Connection.initializeAssets(id: UUID, market: MarketInitializer) {
        val catalog = """SELECT id, ticker, base_price_usd FROM assets"""
        val insert = """
            INSERT INTO game_asset_states (simulation_id, asset_id, price_usd, trend_rate, trend_days_left)
            VALUES (?, ?, ?, ?, ?)
        """.trimIndent()
        prepareStatement(insert).use { batch ->
            createStatement().use { query ->
                query.executeQuery(catalog).use { rows ->
                    while (rows.next()) {
                        val trend = market.company(rows.getString("ticker"))
                        batch.setObject(1, id)
                        batch.setObject(2, rows.getObject("id"))
                        batch.setBigDecimal(3, rows.getBigDecimal("base_price_usd"))
                        batch.setBigDecimal(4, trend.rate)
                        batch.setInt(5, trend.days)
                        batch.addBatch()
                    }
                }
            }
            batch.executeBatch()
        }
        val history = """
            INSERT INTO game_price_history (simulation_id, asset_id, game_day, price_usd)
            SELECT simulation_id, asset_id, 0, price_usd FROM game_asset_states WHERE simulation_id = ?
        """.trimIndent()
        prepareStatement(history).use { statement ->
            statement.setObject(1, id)
            check(statement.executeUpdate() == GameConfig.ASSET_COUNT) { "Unexpected game asset count" }
        }
    }

    private fun ResultSet.readSimulation(): Simulation? {
        if (!next()) return null
        return Simulation(
            id = getObject("id", UUID::class.java),
            initialCashUsd = getBigDecimal("initial_cash_usd"),
            cashBalanceUsd = getBigDecimal("cash_balance_usd"),
            currentDay = getInt("current_day"),
            status = getString("status"),
            marketTrend = MarketTrend.valueOf(getString("market_trend")),
        )
    }
}

internal data class LockedSimulation(
    val userId: UUID,
    val active: Boolean,
    val cashBalanceUsd: BigDecimal,
    val day: Int,
    val seed: Long,
    val global: GlobalTrend,
)

internal fun Connection.lockSimulation(id: UUID): LockedSimulation? = prepareStatement(
    "SELECT user_id, status, cash_balance_usd, current_day, seed, market_trend, market_trend_rate, market_trend_days_left " +
         "FROM simulation_runs " +
         "WHERE id = ? FOR UPDATE",
).use { statement ->
    statement.setObject(1, id)
    statement.executeQuery().use { rows ->
        if (rows.next()) LockedSimulation(
            rows.getObject("user_id", UUID::class.java),
            rows.getString("status") == "ACTIVE",
            rows.getBigDecimal("cash_balance_usd"),
            rows.getInt("current_day"),
            rows.getLong("seed"),
            GlobalTrend(MarketTrend.valueOf(rows.getString("market_trend")),
                Trend(rows.getBigDecimal("market_trend_rate"), rows.getInt("market_trend_days_left"))),
        ) else null
    }
}

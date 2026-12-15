package com.am24.simulation

import com.am24.game.events.GameEvent
import com.am24.game.config.Sector
import com.am24.portfolio.ClosingEquity
import com.am24.progression.AchievementEngine
import com.am24.progression.completionXp
import com.am24.portfolio.capturePortfolio
import com.am24.game.config.GameConfig
import com.am24.game.config.RiskLevel
import com.am24.game.market.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.math.RoundingMode
import java.math.BigDecimal
import java.sql.Connection
import java.util.UUID
import javax.sql.DataSource

@Serializable
internal data class Quote(
    val assetId: String, val ticker: String, val name: String, val description: String,
    val sector: String, val riskLevel: String, val status: String, val priceUsd: String,
    val changeUsd: String, val changePct: String?,
)

@Serializable
internal data class PricePoint(val day: Int, val priceUsd: String)

internal suspend fun <T> DataSource.gameTransaction(action: (Connection) -> T) = withContext(Dispatchers.IO) {
    connection.use { db ->
        db.transactionIsolation = Connection.TRANSACTION_READ_COMMITTED
        db.autoCommit = false
        try {
            val result = action(db)
            ensureActive()
            db.commit()
            result
        } catch (failure: Throwable) {
            runCatching { db.rollback() }.onFailure { failure.addSuppressed(it) }
            throw failure
        }
    }
}

internal class MarketRepository(private val pool: DataSource) {
    suspend fun next(owner: UUID, game: UUID, request: UUID, day: Int) =
        pool.gameTransaction { db -> JdbcDay(db, game).advance(owner, game, request, day) }

    suspend fun result(owner: UUID, game: UUID) = withContext(Dispatchers.IO) {
        pool.connection.use { it.readGameResult(owner, game) }
    }

    suspend fun quotes(owner: UUID, game: UUID) = withContext(Dispatchers.IO) {
        pool.connection.use { db ->
            db.prepareStatement("""
                SELECT a.id, a.ticker, a.name, a.description, a.sector, a.risk_level,
                       s.status, s.price_usd, h.price_usd AS previous
                FROM simulation_runs r
                JOIN game_asset_states s ON s.simulation_id = r.id
                JOIN assets a ON a.id = s.asset_id
                LEFT JOIN LATERAL (
                    SELECT price_usd FROM game_price_history
                    WHERE simulation_id = r.id AND asset_id = a.id
                    ORDER BY game_day DESC OFFSET 1 LIMIT 1
                ) h ON true
                WHERE r.id = ? AND r.user_id = ? ORDER BY a.ticker
            """.trimIndent()).use { sql ->
                sql.setObject(1, game)
                sql.setObject(2, owner)
                sql.executeQuery().use { rows ->
                    buildList {
                        while (rows.next()) {
                            val price = rows.getBigDecimal("price_usd")
                            val previous = rows.getBigDecimal("previous") ?: price
                            val change = price - previous
                            val pct = if (previous.signum() == 0) null else
                                change.movePointRight(2).divide(previous, 2, RoundingMode.HALF_UP).toPlainString()
                            add(Quote(rows.getString("id"), rows.getString("ticker"), rows.getString("name"),
                                rows.getString("description"), rows.getString("sector"), rows.getString("risk_level"),
                                rows.getString("status"), price.toPlainString(), change.toPlainString(), pct))
                        }
                    }.ifEmpty { throw GameError("GAME_NOT_FOUND") }
                }
            }
        }
    }

    suspend fun history(owner: UUID, game: UUID, asset: UUID) = withContext(Dispatchers.IO) {
        pool.connection.use { db ->
            db.prepareStatement("""
                SELECT h.game_day, h.price_usd FROM game_price_history h
                JOIN simulation_runs r ON r.id = h.simulation_id
                WHERE r.id = ? AND r.user_id = ? AND h.asset_id = ? ORDER BY h.game_day
            """.trimIndent()).use { sql ->
                sql.setObject(1, game)
                sql.setObject(2, owner)
                sql.setObject(3, asset)
                sql.executeQuery().use { rows ->
                    buildList {
                        while (rows.next()) add(PricePoint(rows.getInt(1), rows.getBigDecimal(2).toPlainString()))
                    }.ifEmpty { throw GameError("HISTORY_NOT_FOUND") }
                }
            }
        }
    }
}

private class JdbcDay(private val db: Connection, private val game: UUID) : DayTransaction {
    private val ids = mutableMapOf<String, UUID>()

    override val ventures = com.am24.ventures.JdbcVentures(db, game)
    override fun lock() = db.lockSimulation(game)

    override fun report(request: UUID) = db.prepareStatement(
        "SELECT report_data FROM game_daily_reports WHERE simulation_id = ? AND client_request_id = ?"
    ).use { sql ->
        sql.setObject(1, game)
        sql.setObject(2, request)
        sql.executeQuery().use { rows ->
            if (rows.next()) Json.decodeFromString<DailyReport>(rows.getString(1)) else null
        }
    }

    override fun market(run: LockedSimulation): MarketState {
        val assets = mutableMapOf<String, AssetState>()
        db.prepareStatement("""
            SELECT s.*, a.ticker, a.risk_level, a.sector FROM game_asset_states s
            JOIN assets a ON a.id = s.asset_id WHERE s.simulation_id = ?
        """.trimIndent()).use { sql ->
            sql.setObject(1, game)
            sql.executeQuery().use { rows ->
                while (rows.next()) {
                    val ticker = rows.getString("ticker")
                    ids[ticker] = rows.getObject("asset_id", UUID::class.java)
                    assets[ticker] = AssetState(rows.getBigDecimal("price_usd"),
                        RiskLevel.valueOf(rows.getString("risk_level")),
                        Trend(rows.getBigDecimal("trend_rate"), rows.getInt("trend_days_left")),
                        Sector.valueOf(rows.getString("sector")),
                        AssetStatus.valueOf(rows.getString("status")))
                }
            }
        }
        check(assets.size == GameConfig.ASSET_COUNT)
        return MarketState(run.global, assets)
    }

    private fun insertEvent(day: Int, event: GameEvent) {
        db.prepareStatement("""
            INSERT INTO game_events (simulation_id, game_day, event_type, target_asset_id,
                                     target_sector, effect_pct, cash_loss_usd)
            VALUES (?, ?, ?, ?, ?, ?, ?)
        """.trimIndent()).use { sql ->
            sql.setObject(1, game)
            sql.setInt(2, day)
            sql.setString(3, event.type.name)
            sql.setObject(4, event.ticker?.let(ids::getValue))
            sql.setString(5, event.sector?.name)
            sql.setBigDecimal(6, event.effectRate)
            sql.setBigDecimal(7, event.cashLossUsd)
            check(sql.executeUpdate() == 1)
        }
    }

    override fun closeMarket(close: DayClose, run: LockedSimulation): ClosingEquity {
        val (state, cash, event) = close
        val day = run.day
        if (event != null) insertEvent(day, event)
        db.prepareStatement("""
            UPDATE game_asset_states SET price_usd = ?, trend_rate = ?, trend_days_left = ?, status = ?
            WHERE simulation_id = ? AND asset_id = ?
        """.trimIndent()).use { sql ->
            for ((ticker, asset) in state.assets) {
                sql.setBigDecimal(1, asset.price)
                sql.setBigDecimal(2, asset.trend.rate)
                sql.setInt(3, asset.trend.days)
                sql.setString(4, asset.status.name)
                sql.setObject(5, game)
                sql.setObject(6, ids.getValue(ticker))
                sql.addBatch()
            }
            check(sql.executeBatch().all { it == 1 })
        }
        db.prepareStatement("""
            INSERT INTO game_price_history (simulation_id, asset_id, game_day, price_usd)
            SELECT simulation_id, asset_id, ?, price_usd FROM game_asset_states WHERE simulation_id = ?
        """.trimIndent()).use { sql ->
            sql.setInt(1, day)
            sql.setObject(2, game)
            check(sql.executeUpdate() == ids.size)
        }
        db.prepareStatement("""
            UPDATE simulation_runs SET market_trend = ?, market_trend_rate = ?,
                market_trend_days_left = ?, cash_balance_usd = ? WHERE id = ? AND current_day = ?
        """.trimIndent()).use { sql ->
            sql.setString(1, state.global.direction.name)
            sql.setBigDecimal(2, state.global.trend.rate)
            sql.setInt(3, state.global.trend.days)
            sql.setBigDecimal(4, cash)
            sql.setObject(5, game)
            sql.setInt(6, day)
            check(sql.executeUpdate() == 1)
        }
        return db.capturePortfolio(run.userId, game, day)
    }

    override fun finish(run: LockedSimulation, status: FinalStatus, equity: BigDecimal): GameResult {
        db.finishGame(game, status, equity, completionXp(status, run.day, dayResolved = true))
        return db.readGameResult(run.userId, game, pendingDailyReport = true)
    }

    override fun award(run: LockedSimulation, equity: BigDecimal, successfulVenture: Boolean,
                       status: FinalStatus?, completionXp: Int) =
        AchievementEngine(db, run.userId).dayClosed(run.day, equity, successfulVenture, status, completionXp)

    override fun save(report: DailyReport) {
        if (report.gameResult == null) {
            db.prepareStatement("UPDATE simulation_runs SET current_day = ? WHERE id = ?").use { sql ->
                sql.setInt(1, report.currentDay)
                sql.setObject(2, game)
                check(sql.executeUpdate() == 1)
            }
        }
        db.prepareStatement("""
            INSERT INTO game_daily_reports (simulation_id, completed_day, client_request_id, report_data)
            VALUES (?, ?, ?, ?::jsonb)
        """.trimIndent()).use { sql ->
            sql.setObject(1, game)
            sql.setInt(2, report.completedDay)
            sql.setObject(3, UUID.fromString(report.clientRequestId))
            sql.setString(4, Json.encodeToString(report))
            check(sql.executeUpdate() == 1)
        }
    }
}

package com.am24.simulation

import com.am24.game.config.GameConfig
import com.am24.portfolio.percentage
import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.sql.Connection
import java.util.UUID

internal enum class FinalStatus { WON, LOST }

internal fun evaluateGameResult(day: Int, equity: BigDecimal, dayResolved: Boolean): FinalStatus? {
    require(day in 1..GameConfig.DURATION_DAYS)
    return when {
        dayResolved && day == GameConfig.DURATION_DAYS ->
            if (equity >= GameConfig.finalVictoryMinimumUsd) FinalStatus.WON else FinalStatus.LOST
        equity <= GameConfig.earlyDefeatMaximumUsd -> FinalStatus.LOST
        else -> null
    }
}

@Serializable
internal data class GameResult(
    val status: String,
    val initialCapitalUsd: String,
    val finalEquityUsd: String,
    val targetEquityUsd: String,
    val totalPnlUsd: String,
    val returnPercent: String,
    val completedDays: Int,
    val tradeCount: Long,
    val completionXp: Int,
)

internal fun Connection.finishGame(game: UUID, status: FinalStatus, equity: BigDecimal, completionXp: Int) {
    prepareStatement("""
        UPDATE simulation_runs SET status = ?, final_value_usd = ?, ended_at = clock_timestamp(),
            completion_xp = ? WHERE id = ? AND status = 'ACTIVE'
    """.trimIndent()).use { sql ->
        sql.setString(1, status.name)
        sql.setBigDecimal(2, equity)
        sql.setInt(3, completionXp)
        sql.setObject(4, game)
        check(sql.executeUpdate() == 1)
    }
    prepareStatement("""
        UPDATE holdings h SET close_price_usd = s.price_usd,
            close_value_usd = round(h.quantity * s.price_usd, 2)
        FROM game_asset_states s
        WHERE h.simulation_id = ? AND s.simulation_id = h.simulation_id AND s.asset_id = h.asset_id
    """.trimIndent()).use { sql ->
        sql.setObject(1, game)
        sql.executeUpdate()
    }
}

internal fun Connection.readGameResult(owner: UUID, game: UUID, pendingDailyReport: Boolean = false): GameResult =
    prepareStatement("""
        SELECT r.status, r.initial_cash_usd, r.final_value_usd, r.completion_xp,
            (SELECT count(*) FROM game_daily_reports WHERE simulation_id = r.id) AS completed_days,
            (SELECT count(*) FROM transactions WHERE simulation_id = r.id) AS trade_count
        FROM simulation_runs r WHERE r.id = ? AND r.user_id = ?
    """.trimIndent()).use { sql ->
        sql.setObject(1, game)
        sql.setObject(2, owner)
        sql.executeQuery().use { rows ->
            if (!rows.next()) throw GameError("GAME_NOT_FOUND")
            val status = rows.getString("status")
            if (status == "ACTIVE") throw GameError("GAME_ACTIVE")
            val initial = rows.getBigDecimal("initial_cash_usd")
            val equity = rows.getBigDecimal("final_value_usd")
            val pnl = equity - initial
            val completedDays = rows.getInt("completed_days") + if (pendingDailyReport) 1 else 0
            GameResult(status, initial.toPlainString(), equity.toPlainString(),
                GameConfig.finalVictoryMinimumUsd.toPlainString(), pnl.toPlainString(),
                percentage(pnl, initial).toPlainString(), completedDays,
                rows.getLong("trade_count"), rows.getInt("completion_xp"))
        }
    }

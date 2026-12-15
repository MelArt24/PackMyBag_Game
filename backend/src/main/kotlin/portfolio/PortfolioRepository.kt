package com.am24.portfolio

import java.sql.Connection
import java.util.UUID
import javax.sql.DataSource

internal class PortfolioRepository(private val pool: DataSource) {
    fun find(owner: UUID, game: UUID?) = pool.connection.use { it.readPortfolio(owner, game) }

    fun history(owner: UUID, game: UUID?): PortfolioHistory? = pool.connection.use { db ->
        db.prepareStatement("""
            SELECT r.id, s.game_day, s.cash_balance_usd, s.holdings_value_usd, s.locked_capital_usd, s.total_value_usd
            FROM simulation_runs r LEFT JOIN portfolio_snapshots s ON s.simulation_id = r.id
            WHERE r.user_id = ? AND ${if (game == null) "r.ended_at IS NULL" else "r.id = ?"}
            ORDER BY s.game_day
        """.trimIndent()).use { sql ->
            sql.setObject(1, owner)
            if (game != null) sql.setObject(2, game)
            sql.executeQuery().use { rows ->
                if (!rows.next()) return null
                val id = rows.getString("id")
                val points = buildList {
                    do {
                        if (rows.getObject("game_day") != null) add(PortfolioPoint(
                            rows.getInt("game_day"), rows.getString("cash_balance_usd"),
                            rows.getString("holdings_value_usd"), rows.getString("locked_capital_usd"),
                            rows.getString("total_value_usd"),
                        ))
                    } while (rows.next())
                }
                PortfolioHistory(id, points)
            }
        }
    }
}

// One statement keeps cash, prices and aggregates consistent even during a concurrent trade.
internal fun Connection.readPortfolio(owner: UUID, game: UUID?): PortfolioState? = prepareStatement("""
    SELECT r.id, r.initial_cash_usd, r.cash_balance_usd, r.current_day,
           (SELECT coalesce(sum(amount_usd), 0.00) FROM startup_investments
            WHERE simulation_id = r.id AND status = 'ACTIVE') AS locked,
           (SELECT coalesce(sum(realized_pnl_usd), 0.00) FROM transactions
            WHERE simulation_id = r.id AND side = 'SELL') AS realized,
           h.asset_id, h.quantity, h.average_cost_usd, a.ticker, a.name, s.price_usd, s.status
    FROM simulation_runs r
    LEFT JOIN holdings h ON h.simulation_id = r.id
    LEFT JOIN game_asset_states s ON s.simulation_id = r.id AND s.asset_id = h.asset_id
    LEFT JOIN assets a ON a.id = h.asset_id
    WHERE r.user_id = ? AND ${if (game == null) "r.ended_at IS NULL" else "r.id = ?"}
    ORDER BY a.ticker
""".trimIndent()).use { sql ->
    sql.setObject(1, owner)
    if (game != null) sql.setObject(2, game)
    sql.executeQuery().use { rows ->
        if (!rows.next()) return null
        val positions = mutableListOf<PortfolioPosition>()
        val state = PortfolioState(rows.getObject("id", UUID::class.java), rows.getBigDecimal("initial_cash_usd"),
            rows.getBigDecimal("cash_balance_usd"), positions, rows.getBigDecimal("locked"),
            rows.getBigDecimal("realized"), rows.getInt("current_day"))
        do {
            val asset = rows.getObject("asset_id", UUID::class.java) ?: continue
            positions.add(PortfolioPosition(asset, rows.getString("ticker"), rows.getString("name"),
                rows.getBigDecimal("quantity"), rows.getBigDecimal("average_cost_usd"),
                rows.getBigDecimal("price_usd"), rows.getString("status")))
        } while (rows.next())
        state
    }
}

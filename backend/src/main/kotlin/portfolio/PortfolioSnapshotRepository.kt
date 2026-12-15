package com.am24.portfolio

import java.math.BigDecimal
import java.sql.Connection
import java.util.UUID

internal data class ClosingEquity(val value: BigDecimal, val change: BigDecimal?)

internal fun Connection.capturePortfolio(owner: UUID, game: UUID, day: Int): ClosingEquity {
    val portfolio = calculatePortfolio(checkNotNull(readPortfolio(owner, game)))
    val previous = prepareStatement(
        "SELECT total_value_usd FROM portfolio_snapshots WHERE simulation_id = ? AND game_day = ?"
    ).use { sql ->
        sql.setObject(1, game)
        sql.setInt(2, day - 1)
        sql.executeQuery().use { rows -> if (rows.next()) rows.getBigDecimal(1) else null }
    }
    prepareStatement("""
        INSERT INTO portfolio_snapshots (simulation_id, game_day, cash_balance_usd, holdings_value_usd,
                                         locked_capital_usd, total_value_usd)
        VALUES (?, ?, ?, ?, ?, ?)
    """.trimIndent()).use { sql ->
        sql.setObject(1, game)
        sql.setInt(2, day)
        sql.setBigDecimal(3, portfolio.state.cashBalanceUsd)
        sql.setBigDecimal(4, portfolio.holdingsValueUsd)
        sql.setBigDecimal(5, portfolio.state.lockedCapitalUsd)
        sql.setBigDecimal(6, portfolio.equityUsd)
        check(sql.executeUpdate() == 1)
    }
    return ClosingEquity(portfolio.equityUsd, previous?.let { portfolio.equityUsd - it })
}

package com.am24.portfolio

import com.am24.simulation.lockSimulation
import java.time.LocalDate
import javax.sql.DataSource

internal class PortfolioSnapshotRepository(private val dataSource: DataSource) {
    fun insertIfActive(date: LocalDate, portfolio: Portfolio): Boolean =
        dataSource.connection.use { connection ->
            connection.autoCommit = false
            try {
                val inserted = connection.lockSimulation(portfolio.simulationId)?.active == true &&
                    connection.prepareStatement(
                        """
                        INSERT INTO portfolio_snapshots (
                            simulation_id, snapshot_date, cash_balance_usd, holdings_value_usd,
                            total_value_usd, valuation_status, recorded_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, clock_timestamp())
                        ON CONFLICT (simulation_id, snapshot_date) DO NOTHING
                        """.trimIndent(),
                    ).use { statement ->
                        statement.setObject(1, portfolio.simulationId)
                        statement.setObject(2, date)
                        statement.setBigDecimal(3, portfolio.cashBalanceUsd)
                        statement.setBigDecimal(4, portfolio.holdingsValueUsd)
                        statement.setBigDecimal(5, portfolio.totalValueUsd)
                        statement.setString(6, portfolio.valuationStatus.name)
                        statement.executeUpdate() == 1
                    }
                connection.commit()
                inserted
            } catch (failure: Exception) {
                try {
                    connection.rollback()
                } catch (rollbackFailure: Exception) {
                    failure.addSuppressed(rollbackFailure)
                }
                throw failure
            }
        }
}

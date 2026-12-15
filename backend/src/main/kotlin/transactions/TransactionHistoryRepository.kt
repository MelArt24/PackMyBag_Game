package com.am24.transactions

import com.am24.trading.readExecution
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.sql.DataSource

internal class TransactionHistoryRepository(private val dataSource: DataSource) {
    suspend fun findActivePage(userId: UUID, limit: Int, offset: Int): TransactionHistoryPage? =
        withContext(Dispatchers.IO) { readPage(userId, limit, offset) }

    private fun readPage(userId: UUID, limit: Int, offset: Int): TransactionHistoryPage? =
        dataSource.connection.use { connection ->
            // One statement reads the active simulation and its trades from the same snapshot.
            val sql = """
                SELECT s.id AS active_simulation_id, page.*
                FROM simulation_runs s
                LEFT JOIN LATERAL (
                    SELECT t.id, t.client_request_id, t.simulation_id, t.asset_id, t.side,
                           t.quantity, t.unit_price_usd, t.gross_amount_usd, t.fee_usd,
                           t.game_day, t.realized_pnl_usd, t.executed_at, a.ticker, a.name
                    FROM transactions t
                    JOIN assets a ON a.id = t.asset_id
                    WHERE t.simulation_id = s.id
                    ORDER BY t.game_day DESC, t.executed_at DESC, t.id DESC
                    LIMIT ? OFFSET ?
                ) page ON TRUE
                WHERE s.user_id = ? AND s.ended_at IS NULL
                ORDER BY page.game_day DESC, page.executed_at DESC, page.id DESC
            """.trimIndent()
            connection.prepareStatement(sql).use { statement ->
                statement.setInt(1, limit)
                statement.setInt(2, offset)
                statement.setObject(3, userId)
                statement.executeQuery().use { rows ->
                    if (!rows.next()) return null
                    val simulationId = rows.getObject("active_simulation_id", UUID::class.java)
                    val transactions = buildList {
                        do {
                            if (rows.getObject("id", UUID::class.java) == null) continue
                            add(
                                TransactionHistoryEntry(
                                    rows.readExecution(), rows.getString("ticker"), rows.getString("name"),
                                )
                            )
                        } while (rows.next())
                    }
                    TransactionHistoryPage(simulationId, limit, offset, transactions)
                }
            }
        }
}

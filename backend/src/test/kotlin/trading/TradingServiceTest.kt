package com.am24.trading

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import java.lang.reflect.Proxy
import java.math.BigDecimal
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset.UTC
import java.util.UUID
import javax.sql.DataSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TradingServiceTest {
    @Test
    fun `first fractional buy writes normalized amounts and returns stored execution`() {
        val fixture = Fixture(price = "200.00")
        val result = fixture.execute()
        assertFalse(result.replayed)
        assertEquals(fixture.transactionId, result.trade.transactionId)
        assertEquals("0.125000", result.trade.quantity.toPlainString())
        assertEquals("200.00", result.trade.unitPriceUsd.toPlainString())
        assertEquals("25.00", result.trade.grossAmountUsd.toPlainString())
        assertEquals("0.06", result.trade.feeUsd.toPlainString())
        assertEquals(fixture.now, result.trade.executedAt)
        assertEquals(BigDecimal("474.94"), fixture.jdbc.parameters("UPDATE simulation_runs")[1])
        val holding = fixture.jdbc.parameters("INSERT INTO holdings")
        assertEquals(result.trade.quantity, holding[3])
        assertEquals(BigDecimal("200.48000000"), holding[4])
        assertTrue(fixture.jdbc.sql.none { "close_price_usd" in it || "close_value_usd" in it })
        assertEquals(listOf("getConnection", "readCommitted", "begin", "commit", "close"), fixture.jdbc.events)
    }

    @Test
    fun `additional purchase uses weighted average acquisition cost`() {
        val fixture = Fixture(
            holding = mapOf("quantity" to BigDecimal("3"), "average_cost_usd" to BigDecimal("100")),
        )
        fixture.execute(fixture.command.copy(quantity = BigDecimal.ONE))
        val holding = fixture.jdbc.parameters("INSERT INTO holdings")
        assertEquals(BigDecimal("4.000000"), holding[3])
        assertEquals(BigDecimal("125.12500000"), holding[4])
    }

    @Test
    fun `fractional partial sale credits rounded proceeds and preserves acquisition cost`() {
        val fixture = Fixture(
            side = TradeSide.SELL, holding = sellHolding, price = "200.05",
        )
        val result = fixture.execute()
        assertFalse(result.replayed)
        assertEquals(TradeSide.SELL, result.trade.side)
        assertEquals(BigDecimal("0.125000"), result.trade.quantity)
        assertEquals(BigDecimal("25.01"), result.trade.grossAmountUsd)
        assertEquals(BigDecimal("0.06"), result.trade.feeUsd)
        assertEquals(BigDecimal("524.95"), fixture.jdbc.parameters("UPDATE simulation_runs")[1])
        val holding = fixture.jdbc.parameters("INSERT INTO holdings")
        assertEquals(BigDecimal("0.875000"), holding[3])
        assertEquals(BigDecimal("100.12345678"), holding[4])
        assertEquals(BigDecimal("12.43"), result.trade.realizedPnlUsd)
        assertEquals(1, result.trade.gameDay)
        assertEquals("SELL", fixture.jdbc.parameters("INSERT INTO transactions")[4])
        assertTrue(fixture.jdbc.sql.none { "SUM(t.quantity)" in it })
        assertEquals(listOf("commit", "close"), fixture.jdbc.events.takeLast(2))
    }

    @Test
    fun `full sale deletes only the sold holding and credits cash`() {
        val fixture = Fixture(side = TradeSide.SELL, holding = sellHolding)
        val result = fixture.execute(fixture.command.copy(quantity = BigDecimal.ONE))
        assertEquals(BigDecimal("200.00"), result.trade.grossAmountUsd)
        assertEquals(BigDecimal("699.50"), fixture.jdbc.parameters("UPDATE simulation_runs")[1])
        assertEquals(
            mapOf<Int, Any?>(1 to fixture.command.simulationId, 2 to fixture.command.assetId),
            fixture.jdbc.parameters("DELETE FROM holdings WHERE simulation_id = ? AND asset_id = ?"),
        )
        assertTrue(fixture.jdbc.sql.none { it.startsWith("INSERT INTO holdings") })
        assertEquals(listOf("commit", "close"), fixture.jdbc.events.takeLast(2))
    }

    @Test
    fun `rejects sales exceeding available holdings including missing positions`() {
        Fixture(side = TradeSide.SELL, holding = sellHolding).run {
            reject(TradeFailure.INSUFFICIENT_HOLDINGS, command.copy(quantity = BigDecimal("1.001")))
        }
        Fixture(side = TradeSide.SELL).reject(TradeFailure.INSUFFICIENT_HOLDINGS)
    }

    @Test
    fun `new sales require an active simulation and a price`() {
        Fixture(side = TradeSide.SELL, holding = sellHolding, archived = true)
            .reject(TradeFailure.SIMULATION_INACTIVE)
        Fixture(side = TradeSide.SELL, holding = sellHolding, price = null)
            .reject(TradeFailure.ASSET_NOT_FOUND)
    }

    @Test
    fun `replays stored sales after archival without financial writes`() {
        for (archived in listOf(false, true)) {
            val fixture = Fixture(
                side = TradeSide.SELL, previousExecution = true, archived = archived,
                now = Instant.parse("2026-11-27T18:00:00Z"), price = null,
            )
            val result = fixture.execute(fixture.command.copy(quantity = BigDecimal("0.12500")))
            assertTrue(result.replayed)
            assertEquals(fixture.transactionId, result.trade.transactionId)
            assertEquals(TradeSide.SELL, result.trade.side)
            assertEquals(BigDecimal("12.44"), result.trade.realizedPnlUsd)
            assertEquals(BigDecimal("0.06"), result.trade.feeUsd)
            assertEquals(BigDecimal("25.00"), result.trade.grossAmountUsd)
            assertEquals(2, fixture.jdbc.sql.size)
            assertEquals(listOf("commit", "close"), fixture.jdbc.events.takeLast(2))
        }
    }

    @Test
    fun `rejects conflicting reuse of a sale request ID`() {
        Fixture(side = TradeSide.SELL, previousExecution = true).run {
            reject(TradeFailure.IDEMPOTENCY_CONFLICT, command.copy(side = TradeSide.BUY))
        }
        Fixture(side = TradeSide.SELL, previousExecution = true).run {
            reject(TradeFailure.IDEMPOTENCY_CONFLICT, command.copy(quantity = BigDecimal.ONE))
        }
    }

    @Test
    fun `rolls back sale proceeds and holding deletion when execution insert fails`() {
        val failure = SQLException("injected transaction write failure")
        val fixture = Fixture(side = TradeSide.SELL, holding = sellHolding, writeFailure = failure)
        assertSame(failure, assertFailsWith<SQLException> {
            fixture.execute(fixture.command.copy(quantity = BigDecimal.ONE))
        })
        val writes = fixture.jdbc.sql.takeLast(3)
        assertTrue(writes[0].startsWith("UPDATE simulation_runs"))
        assertTrue(writes[1].startsWith("DELETE FROM holdings"))
        assertTrue(writes[2].startsWith("INSERT INTO transactions"))
        assertEquals(listOf("rollback", "close"), fixture.jdbc.events.takeLast(2))
        assertFalse("commit" in fixture.jdbc.events)
    }

    private val sellHolding = mapOf(
        "quantity" to BigDecimal.ONE, "average_cost_usd" to BigDecimal("100.12345678"),
    )

    @Test
    fun `newly inserted achievement awards XP and crosses the level boundary`() {
        val fixture = Fixture(insertUnlock = true)
        val award = checkNotNull(fixture.execute().progression)
        assertEquals(listOf("FIRST_INVESTMENT"), award.newlyUnlockedAchievements.map { it.code })
        assertEquals(20, award.gainedXp)
        assertEquals(100, award.totalXp)
        assertEquals(1, award.previousLevel)
        assertEquals(2, award.level)
        assertEquals(100, fixture.jdbc.parameters("UPDATE user_progress")[1])
        assertTrue(fixture.jdbc.sql.any { it.startsWith("UPDATE transactions SET progression_data") })
        assertEquals(listOf("commit", "close"), fixture.jdbc.events.takeLast(2))
    }

    @Test
    fun `no inserted unlock leaves XP unchanged`() {
        val fixture = Fixture()
        assertEquals(0, fixture.execute().progression?.gainedXp)
        assertTrue(fixture.jdbc.sql.none { it.startsWith("UPDATE user_progress") })
    }

    @Test
    fun `progression failure rolls back the entire trade`() {
        val failure = SQLException("Injected progression failure")
        val fixture = Fixture(progressionFailure = failure)
        assertSame(failure, assertFailsWith<SQLException> { fixture.execute() })
        assertEquals(listOf("rollback", "close"), fixture.jdbc.events.takeLast(2))
        assertFalse("commit" in fixture.jdbc.events)
    }

    @Test
    fun `replay uses the stored progression receipt`() {
        val failure = SQLException("Progression must not run on replay")
        val fixture = Fixture(previousExecution = true, progressionFailure = failure)
        val execution = fixture.execute()
        assertTrue(execution.replayed)
        assertEquals(20, execution.progression?.gainedXp)
        assertEquals(100, execution.progression?.totalXp)
        assertEquals(2, execution.progression?.level)
        assertEquals(2, fixture.jdbc.sql.size)
    }

    @Test
    fun `rejects invalid orders before any financial write`() {
        Fixture(cash = "24.99").reject(TradeFailure.INSUFFICIENT_CASH)
        Fixture(cash = "25.05").reject(TradeFailure.INSUFFICIENT_CASH)
        Fixture(price = "0.01").reject(TradeFailure.MINIMUM_BUY_AMOUNT)
        Fixture(price = null).reject(TradeFailure.ASSET_NOT_FOUND)
        for (side in TradeSide.entries) {
            Fixture(side = side, status = "BANKRUPT", price = "0").reject(TradeFailure.ASSET_BANKRUPT)
            Fixture(side = side, day = 2).reject(TradeFailure.STALE_DAY)
        }
    }

    @Test
    fun `replay compares the original day before checking current day`() {
        assertEquals(1, Fixture(previousExecution = true, day = 2).execute().trade.gameDay)
        Fixture(previousExecution = true, day = 2).run {
            reject(TradeFailure.IDEMPOTENCY_CONFLICT, command.copy(expectedDay = 2))
        }
    }

    @Test
    fun `replays original execution with numeric quantity equality and no market checks`() {
        for (fixture in listOf(
            Fixture(previousExecution = true),
            Fixture(previousExecution = true, archived = true, cash = "0", day = 2, price = null),
            Fixture(previousExecution = true, now = Instant.parse("2026-11-27T18:00:00Z")),
        )) {
            val result = fixture.execute(fixture.command.copy(quantity = BigDecimal("0.12500")))
            assertTrue(result.replayed)
            assertEquals(fixture.transactionId, result.trade.transactionId)
            assertEquals(Instant.parse("2026-11-27T15:00:00Z"), result.trade.executedAt)
            assertEquals(2, fixture.jdbc.sql.size)
            assertTrue(fixture.jdbc.sql.first().endsWith("FOR UPDATE"))
            assertTrue("commit" in fixture.jdbc.events)
        }
    }

    @Test
    fun `checks owner before looking up execution and rejects conflicting requests`() {
        val foreign = Fixture(previousExecution = true)
        foreign.reject(TradeFailure.SIMULATION_NOT_FOUND, userId = UUID.randomUUID())
        assertEquals(1, foreign.jdbc.sql.size)
        Fixture(simulationExists = false).reject(TradeFailure.SIMULATION_NOT_FOUND)
        Fixture(archived = true).reject(TradeFailure.SIMULATION_INACTIVE)
        Fixture(previousExecution = true).run {
            reject(TradeFailure.IDEMPOTENCY_CONFLICT, command.copy(quantity = BigDecimal.ONE))
        }
        Fixture(previousExecution = true).run {
            reject(TradeFailure.IDEMPOTENCY_CONFLICT, command.copy(side = TradeSide.SELL))
        }
        Fixture(previousExecution = true).run {
            reject(TradeFailure.IDEMPOTENCY_CONFLICT, command.copy(assetId = UUID.randomUUID()))
        }
    }

    @Test
    fun `rolls back cash and holding writes when execution insert fails`() {
        val failure = SQLException("injected transaction write failure")
        val fixture = Fixture(writeFailure = failure)
        assertSame(failure, assertFailsWith<SQLException> { fixture.execute() })
        val writes = fixture.jdbc.sql.takeLast(3)
        assertTrue(writes[0].startsWith("UPDATE simulation_runs"))
        assertTrue(writes[1].startsWith("INSERT INTO holdings"))
        assertTrue(writes[2].startsWith("INSERT INTO transactions"))
        assertEquals(listOf("rollback", "close"), fixture.jdbc.events.takeLast(2))
        assertFalse("commit" in fixture.jdbc.events)
    }

    @Test
    fun `rolls back and propagates cancellation from the transaction`() {
        val fixture = Fixture(writeFailure = CancellationException("cancelled"))
        assertFailsWith<CancellationException> { fixture.execute() }
        assertEquals(listOf("rollback", "close"), fixture.jdbc.events.takeLast(2))
    }

    @Test
    fun `trade fees can finish the game at the exact defeat threshold`() {
        val fixture = Fixture(cash = "100.06")
        fixture.execute()
        val completion = fixture.jdbc.parameters("UPDATE simulation_runs SET status")
        assertEquals("LOST", completion[1])
        assertEquals(BigDecimal("100.00"), completion[2])
        assertEquals(0, completion[3])
        assertTrue(fixture.jdbc.sql.any { it.startsWith("UPDATE holdings") })
        assertEquals(listOf("commit", "close"), fixture.jdbc.events.takeLast(2))
    }

    private class Fixture(
        val now: Instant = Instant.parse("2026-11-27T15:00:00Z"),
        cash: String = "500.00",
        day: Int = 1,
        val price: String? = "200",
        holding: Map<String, Any?>? = null,
        previousExecution: Boolean = false,
        archived: Boolean = false,
        simulationExists: Boolean = true,
        status: String = "ACTIVE",
        writeFailure: Throwable? = null,
        side: TradeSide = TradeSide.BUY,
        progressionFailure: Throwable? = null,
        insertUnlock: Boolean = false,
    ) {
        val userId = UUID.randomUUID()
        val transactionId = UUID.randomUUID()
        val command = TradeCommand(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            side, BigDecimal("0.125"), 1)
        private val clock = Clock.fixed(now, UTC)
        val jdbc = TradingJdbc { sql, parameters ->
            when {
                sql.startsWith("SELECT user_id") -> if (simulationExists) mapOf(
                    "user_id" to userId, "status" to if (archived) "LOST" else "ACTIVE",
                    "current_day" to day, "seed" to 42L, "market_trend" to "BULL",
                    "market_trend_rate" to BigDecimal("0.01"), "market_trend_days_left" to 5,
                    "cash_balance_usd" to BigDecimal(cash),
                ) else null
                sql.startsWith("SELECT total_xp") -> {
                    progressionFailure?.let { throw it }
                    assertTrue(sql.endsWith("FOR NO KEY UPDATE"))
                    mapOf("total_xp" to 80)
                }
                sql.startsWith("WITH eligible") -> {
                    assertTrue("ON CONFLICT (user_id, achievement_id) DO NOTHING" in sql)
                    if (insertUnlock) mapOf(
                        "code" to "FIRST_INVESTMENT", "name" to "First Investment",
                        "description" to "Buy shares for the first time.", "xp_reward" to 20,
                        "icon_key" to "achievement_first_steps", "unlocked_color" to null,
                        "unlocked_at" to now.atOffset(UTC),
                    ) else null
                }
                sql.startsWith("SELECT r.id, r.initial_cash_usd") -> mapOf(
                    "id" to command.simulationId, "initial_cash_usd" to BigDecimal("10000.00"),
                    "cash_balance_usd" to BigDecimal(if (cash == "100.06") "75.00" else "9975.00"), "current_day" to day,
                    "locked" to BigDecimal("0.00"), "realized" to BigDecimal.ZERO,
                    "asset_id" to command.assetId, "quantity" to BigDecimal("0.125000"),
                    "average_cost_usd" to BigDecimal("200.48"), "ticker" to "ABC",
                    "name" to "Example", "price_usd" to BigDecimal(requireNotNull(price)),
                    "status" to status,
                )
                "FROM transactions WHERE" in sql -> if (previousExecution) executionRow(mapOf(
                    1 to command.simulationId, 2 to command.assetId, 3 to command.clientRequestId, 4 to side.name,
                    5 to BigDecimal("0.125000"), 6 to BigDecimal("200.00"),
                    7 to BigDecimal("25.00"), 8 to BigDecimal("0.06"),
                    9 to Instant.parse("2026-11-27T15:00:00Z").atOffset(UTC),
                    10 to 1, 11 to if (side == TradeSide.SELL) BigDecimal("12.44") else null,
                )) + ("progression_data" to """{"newlyUnlockedAchievements":[],"gainedXp":20,
                    "previousLevel":1,"level":2,"totalXp":100}""") else null
                "FROM game_asset_states" in sql -> {
                    assertTrue("WHERE simulation_id = ? AND asset_id = ?" in sql)
                    assertEquals(command.simulationId, parameters[1])
                    assertEquals(command.assetId, parameters[2])
                    price?.let { mapOf("price_usd" to BigDecimal(it), "status" to status) }
                }
                "FROM holdings" in sql -> holding
                sql.startsWith("INSERT INTO transactions") -> {
                    writeFailure?.let { throw it }
                    executionRow(parameters)
                }
                else -> error("Unexpected query: $sql")
            }
        }
        private val service = TradingService(TradingRepository(jdbc.dataSource), clock)

        fun execute(command: TradeCommand = this.command, userId: UUID = this.userId): TradeExecution =
            runBlocking { service.execute(userId, command) }

        fun reject(failure: TradeFailure, command: TradeCommand = this.command, userId: UUID = this.userId) {
            assertEquals(failure, assertFailsWith<TradeValidationException> { execute(command, userId) }.failure)
            assertTrue(jdbc.sql.none { it.startsWith("UPDATE") || it.startsWith("INSERT") || it.startsWith("DELETE") })
            assertEquals(listOf("rollback", "close"), jdbc.events.takeLast(2))
        }

        private fun executionRow(parameters: Map<Int, Any?>): Map<String, Any?> {
            val columns = listOf("simulation_id", "asset_id", "client_request_id", "side", "quantity",
                "unit_price_usd", "gross_amount_usd", "fee_usd", "executed_at", "game_day", "realized_pnl_usd")
            return columns.mapIndexed { index, column -> column to parameters.getValue(index + 1) }.toMap() +
                ("id" to transactionId)
        }
    }

    private class TradingJdbc(private val query: (String, Map<Int, Any?>) -> Map<String, Any?>?) {
        val events = mutableListOf<String>()
        private val statements = linkedMapOf<String, MutableMap<Int, Any?>>()
        val sql get() = statements.keys.toList()

        fun parameters(prefix: String) = statements.entries.single { it.key.startsWith(prefix) }.value

        val dataSource = stub<DataSource> { method, _ ->
            check(method == "getConnection")
            events += method
            stub<Connection> { operation, args ->
                when (operation) {
                    "setTransactionIsolation" -> {
                        assertEquals(Connection.TRANSACTION_READ_COMMITTED, args[0])
                        events += "readCommitted"
                        null
                    }
                    "setAutoCommit" -> {
                        assertEquals(false, args[0])
                        events += "begin"
                        null
                    }
                    "createArrayOf" -> stub<java.sql.Array> { method, _ ->
                        check(method == "free")
                        null
                    }
                    "prepareStatement" -> statement((args[0] as String).trim().replace(Regex("\\s+"), " "))
                    "commit", "rollback", "close" -> { events += operation; null }
                    else -> error("Unexpected connection operation: $operation")
                }
            }
        }

        private fun statement(sql: String): PreparedStatement {
            val parameters = mutableMapOf<Int, Any?>()
            check(statements.put(sql, parameters) == null)
            return stub { method, args ->
                when (method) {
                    "setInt", "setObject", "setBigDecimal", "setString", "setArray" -> { parameters[args[0] as Int] = args[1]; null }
                    "executeQuery" -> resultSet(query(sql, parameters))
                    "executeUpdate" -> 1
                    "close" -> null
                    else -> error("Unexpected statement operation: $method")
                }
            }
        }

        private fun resultSet(row: Map<String, Any?>?): ResultSet {
            var read = false
            return stub { method, args ->
                when (method) {
                    "next" -> (row != null && !read).also { read = true }
                    "getObject", "getString", "getBigDecimal", "getInt", "getLong" ->
                        requireNotNull(row).getValue(args[0] as String)
                    "close" -> null
                    else -> error("Unexpected result operation: $method")
                }
            }
        }
    }
}

private inline fun <reified T> stub(crossinline invoke: (String, Array<out Any?>) -> Any?): T =
    T::class.java.cast(Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
        invoke(method.name, args ?: emptyArray())
    })

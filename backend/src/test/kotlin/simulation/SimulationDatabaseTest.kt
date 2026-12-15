package com.am24.simulation

import com.am24.AccessTokens
import com.am24.portfolio.PortfolioRepository
import com.am24.portfolio.PortfolioService
import com.am24.trading.TradeCommand
import com.am24.trading.TradeSide
import com.am24.trading.TradingRepository
import com.am24.trading.TradingService
import com.am24.transactions.TransactionHistoryRepository
import kotlinx.coroutines.runBlocking
import com.am24.configureSecurity
import com.am24.configureSerialization
import com.am24.configureStatusPages
import com.am24.login.testSigningConfig
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.post
import io.ktor.client.request.get
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import io.ktor.http.HttpStatusCode
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.junit.Assume.assumeTrue
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.Path
import java.sql.SQLException
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SimulationDatabaseTest {
    @Test
    fun `concurrent creation leaves one active run and preserves history and progression`() =
        withDatabase(::verifyInitialization)

    private fun withDatabase(verify: (HikariDataSource) -> Unit) {
        val jdbcUrl = System.getenv("SIMULATION_TEST_DB_JDBC_URL")
        assumeTrue("Set SIMULATION_TEST_DB_JDBC_URL to a disposable local PostgreSQL database", !jdbcUrl.isNullOrBlank())
        require(Regex("""jdbc:postgresql://(localhost|127\.0\.0\.1):[0-9]+/packmybag_simulation_test""").matches(requireNotNull(jdbcUrl))) {
            "Use a local database named packmybag_simulation_test"
        }

        val schema = "simulation_test_" + UUID.randomUUID().toString().replace("-", "")
        val config = HikariConfig().apply {
            setJdbcUrl(jdbcUrl)
            username = System.getenv("SIMULATION_TEST_DB_USERNAME")
            password = System.getenv("SIMULATION_TEST_DB_PASSWORD")
            maximumPoolSize = 4
        }
        HikariDataSource(config).use { adminPool ->
            adminPool.execute("CREATE SCHEMA $schema")
            try {
                config.schema = schema
                HikariDataSource(config).use { pool ->
                    pool.execute(Files.readString(Path.of("../database/packmybag_schema.sql")))
                    verify(pool)
                }
            } finally {
                adminPool.execute("DROP SCHEMA $schema CASCADE")
            }
        }
    }

    @Test
    fun nextDayApiAndAtomicity() = withDatabase { pool ->
        pool.execute(Files.readString(Path.of("../database/packmybag_seed.sql")))
        val owner = UUID.randomUUID()
        pool.execute("""
            INSERT INTO users (id,nickname,email,password_hash) VALUES ('$owner','Owner','test@example.com','unused');
            INSERT INTO user_progress (user_id) VALUES ('$owner');
        """.trimIndent())
        val game = assertNotNull(SimulationRepository(pool).create(owner) { 42L }).id
        val tokens = AccessTokens(testSigningConfig())
        val token = tokens.issue(owner, UUID.randomUUID(), Instant.now())
        val other = tokens.issue(UUID.randomUUID(), UUID.randomUUID(), Instant.now())
        val path = "/games/$game"
        val key = UUID.randomUUID()
        fun snapshot() = listOf("simulation_runs", "game_asset_states", "game_price_history", "portfolio_snapshots", "game_events", "game_daily_reports")
            .map { pool.read("SELECT jsonb_agg(to_jsonb(t) ORDER BY to_jsonb(t))::text FROM $it t") }
        testApplication {
            environment { config = MapApplicationConfig() }
            application {
                configureSecurity(tokens)
                configureSerialization()
                configureStatusPages()
                routing { marketRoutes(MarketRepository(pool)) }
            }
            suspend fun next(id: UUID, day: Int, auth: String = token) = client.post("$path/next-day") {
                bearerAuth(auth)
                contentType(ContentType.Application.Json)
                setBody("""{"clientRequestId":"$id","expectedDay":$day}""")
            }
            suspend fun quotes() = Json.decodeFromString<List<Quote>>(
                client.get("$path/market") { bearerAuth(token) }.bodyAsText())
            assertEquals(HttpStatusCode.Unauthorized, client.get("$path/market").status)
            assertEquals(HttpStatusCode.BadRequest, client.post("$path/next-day") {
                bearerAuth(token)
                contentType(ContentType.Application.Json)
                setBody("{}")
            }.status)
            val initial = quotes()
            assertEquals(20, initial.size)
            assertEquals("0.00", initial.first().changeUsd)
            val history = "$path/market/${initial.first().assetId}/history"
            for (url in listOf("$path/market", history)) {
                assertEquals(HttpStatusCode.NotFound, client.get(url) { bearerAuth(other) }.status)
            }
            assertEquals(HttpStatusCode.NotFound, next(key, 1, other).status)
            val before = snapshot()
            pool.execute("ALTER TABLE game_daily_reports ADD CONSTRAINT fail_report CHECK (completed_day <> 1)")
            assertEquals(HttpStatusCode.InternalServerError, next(key, 1).status)
            assertEquals(before, snapshot())
            pool.execute("ALTER TABLE game_daily_reports DROP CONSTRAINT fail_report")
            val retries = coroutineScope { List(3) { async { next(key, 1) } }.awaitAll() }
            retries.forEach { assertEquals(HttpStatusCode.OK, it.status) }
            val first = retries.map { it.bodyAsText() }.distinct().single()
            assertEquals(HttpStatusCode.NotFound, next(key, 1, other).status)
            val report = Json.decodeFromString<DailyReport>(first)
            assertEquals(2, report.currentDay)
            val loss = report.event?.cashLossUsd?.toBigDecimal() ?: BigDecimal("0.00")
            assertEquals((BigDecimal("10000.00") - loss).toPlainString(), report.equityUsd)
            assertEquals(loss.negate().toPlainString(), report.equityChangeUsd)
            assertEquals(if (report.event == null) "0" else "1",
                pool.read("SELECT count(*) FROM game_events WHERE game_day = 1"))
            assertEquals(HttpStatusCode.Conflict, next(key, 2).status)
            assertEquals(HttpStatusCode.Conflict, next(UUID.randomUUID(), 1).status)
            val results = coroutineScope { List(2) { async { next(UUID.randomUUID(), 2).status } }.awaitAll() }
            assertEquals(setOf(HttpStatusCode.OK, HttpStatusCode.Conflict), results.toSet())
            assertEquals(first, next(key, 1).bodyAsText())
            assertEquals("2", pool.read("SELECT count(*) FROM game_daily_reports"))
            assertEquals("3", pool.read("SELECT count(*) FROM portfolio_snapshots"))
            assertEquals("60", pool.read("SELECT count(*) FROM game_price_history"))
            val points = Json.decodeFromString<List<PricePoint>>(client.get(history) { bearerAuth(token) }.bodyAsText())
            assertEquals(listOf(0, 1, 2), points.map { it.day })
            assertEquals(initial.first().priceUsd, points.first().priceUsd)
            val quote = quotes().first()
            assertEquals(quote.priceUsd, points.last().priceUsd)
            assertEquals(quote.changeUsd, (quote.priceUsd.toBigDecimal() - points[1].priceUsd.toBigDecimal()).toPlainString())
            pool.execute("UPDATE simulation_runs SET current_day = 59")
            assertEquals(HttpStatusCode.OK, next(UUID.randomUUID(), 59).status)
            assertEquals(HttpStatusCode.Conflict, client.get("$path/result") { bearerAuth(token) }.status)
            val finalKey = UUID.randomUUID()
            val finalResponse = next(finalKey, 60)
            assertEquals(HttpStatusCode.OK, finalResponse.status)
            val finalBody = finalResponse.bodyAsText()
            val finalReport = Json.decodeFromString<DailyReport>(finalBody)
            assertEquals("LOST", finalReport.gameResult?.status)
            assertEquals(30, finalReport.gameResult?.completionXp)
            assertEquals(80, finalReport.progression?.gainedXp)
            assertEquals("100", pool.read("SELECT total_xp FROM user_progress WHERE user_id = '$owner'"))
            assertEquals(60, finalReport.completedDay)
            assertEquals(60, finalReport.currentDay)
            assertEquals(finalBody, next(finalKey, 60).bodyAsText())
            assertEquals(HttpStatusCode.Conflict, next(UUID.randomUUID(), 60).status)
            assertEquals(HttpStatusCode.NotFound, client.get("$path/result") { bearerAuth(other) }.status)
            val resultResponse = client.get("$path/result") { bearerAuth(token) }
            assertEquals(HttpStatusCode.OK, resultResponse.status)
            assertEquals(finalReport.gameResult, Json.decodeFromString<GameResult>(resultResponse.bodyAsText()))
            assertEquals("60", pool.read("SELECT current_day FROM simulation_runs"))
        }
    }

    @Test
    fun portfolioSnapshotsAndArchivedOwnership() = withDatabase { pool ->
        pool.execute(Files.readString(Path.of("../database/packmybag_seed.sql")))
        val owner = UUID.randomUUID()
        val other = UUID.randomUUID()
        pool.execute("""
            INSERT INTO users (id,nickname,email,password_hash) VALUES ('$owner','Owner','test@example.com','unused');
            INSERT INTO user_progress (user_id) VALUES ('$owner');
        """.trimIndent())
        val games = SimulationRepository(pool)
        val game = assertNotNull(games.create(owner) { 42L }).id
        val asset = UUID.fromString(pool.read("SELECT id FROM assets ORDER BY ticker LIMIT 1"))
        val portfolio = PortfolioService(PortfolioRepository(pool))
        val trades = TradingService(TradingRepository(pool))
        val transactions = TransactionHistoryRepository(pool)
        val market = MarketRepository(pool)
        runBlocking {
            val initial = assertNotNull(portfolio.history(owner, null))
            assertEquals(0, initial.points.single().gameDay)
            assertEquals("10000.00", initial.points.single().equityUsd)
            val buy = TradeCommand(UUID.randomUUID(), game, asset, TradeSide.BUY, BigDecimal("1.5"), 1)
            trades.execute(owner, buy)
            assertEquals(initial, portfolio.history(owner, game))
            val report = market.next(owner, game, UUID.randomUUID(), 1)
            val closing = assertNotNull(portfolio.find(owner, game))
            assertEquals(closing.equityUsd.toPlainString(), report.equityUsd)
            assertEquals(closing.totalPnlUsd.toPlainString(), report.equityChangeUsd)
            val history = assertNotNull(portfolio.history(owner, game))
            assertEquals(listOf(0, 1), history.points.map { it.gameDay })
            assertEquals(report.equityUsd, history.points.last().equityUsd)
            val sale = trades.execute(owner, buy.copy(clientRequestId = UUID.randomUUID(), side = TradeSide.SELL,
                quantity = BigDecimal("0.5"), expectedDay = 2)).trade
            assertEquals(history, portfolio.history(owner, game))
            pool.execute("""
                INSERT INTO startup_offers (simulation_id,template_code,category,available_from_day,available_until_day)
                VALUES ('$game','a','GROWTH',1,1), ('$game','b','GROWTH',2,2);
                INSERT INTO startup_investments (simulation_id,offer_id,client_request_id,amount_usd,invested_day,maturity_day)
                SELECT simulation_id,id,gen_random_uuid(),100,2,5 FROM startup_offers WHERE template_code='b';
                INSERT INTO startup_investments (simulation_id,offer_id,client_request_id,amount_usd,invested_day,maturity_day,
                    status,outcome,payout_usd)
                SELECT simulation_id,id,gen_random_uuid(),200,1,2,'RESOLVED','FAILURE',0
                FROM startup_offers WHERE template_code='a';
                UPDATE game_asset_states SET price_usd=0, status='BANKRUPT' WHERE asset_id='$asset' AND simulation_id='$game';
                UPDATE simulation_runs SET status='LOST', ended_at=now(), final_value_usd=cash_balance_usd+100,
                    completion_xp=0 WHERE id='$game';
            """.trimIndent())
            val active = assertNotNull(games.create(owner) { 77L }).id
            assertEquals(active, assertNotNull(portfolio.find(owner, null)).state.simulationId)
            val archived = assertNotNull(portfolio.find(owner, game))
            assertEquals(BigDecimal("100.00"), archived.state.lockedCapitalUsd)
            assertEquals(sale.realizedPnlUsd, archived.state.realizedPnlUsd)
            assertEquals(BigDecimal("0.00"), archived.holdings.single().marketValueUsd)
            assertEquals(history, portfolio.history(owner, game))
            assertEquals(2, assertNotNull(transactions.findPage(owner, game, 20, 0)).transactions.size)
            assertEquals(0, assertNotNull(transactions.findPage(owner, null, 20, 0)).transactions.size)
            assertNull(portfolio.find(other, game))
            assertNull(portfolio.history(other, game))
            assertNull(transactions.findPage(other, game, 20, 0))
        }
    }

    private fun verifyInitialization(pool: HikariDataSource) {
        val owner = UUID.randomUUID()
        val other = UUID.randomUUID()
        pool.execute("""
            INSERT INTO users (id, nickname, email, password_hash)
            VALUES ('$owner', 'Owner', 'owner@example.com', 'unused'),
                   ('$other', 'Other', 'other@example.com', 'unused');
            INSERT INTO user_progress (user_id, total_xp) VALUES ('$owner', 42), ('$other', 0);
            INSERT INTO achievements (code, name, description, icon_key)
            VALUES ('test', 'Test', 'Test', 'test');
            INSERT INTO user_achievements (user_id, achievement_id)
            SELECT '$owner', id FROM achievements WHERE code = 'test';
        """.trimIndent())

        val repository = SimulationRepository(pool)
        val service = SimulationService(repository)
        assertNull(repository.findActive(owner))
        pool.execute("""
            INSERT INTO simulation_runs (user_id, status, seed, market_trend, market_trend_rate, market_trend_days_left, ended_at, final_value_usd, completion_xp)
            VALUES ('$owner', 'LOST', 1, 'BULL', 0.01, 5, now(), 40, 0);
        """.trimIndent())
        assertNull(repository.findActive(owner))

        val archivedSql = "SELECT row_to_json(s)::text FROM simulation_runs s WHERE ended_at IS NOT NULL"
        val progressSql = "SELECT total_xp::text FROM user_progress WHERE user_id = '$owner'"
        val achievementSql = """SELECT row_to_json(ua)::text FROM user_achievements ua
            JOIN achievements a ON a.id = ua.achievement_id WHERE a.code = 'test'"""
        val archived = pool.read(archivedSql)
        val achievement = pool.read(achievementSql)

        assertFailsWith<IllegalStateException> { repository.create(owner) { 1L } }
        assertNull(repository.findActive(owner))
        pool.execute(Files.readString(Path.of("../database/packmybag_seed.sql")))
        val tokens = AccessTokens(testSigningConfig())
        val token = tokens.issue(owner, UUID.randomUUID(), Instant.now())
        testApplication {
            environment { config = MapApplicationConfig() }
            application {
                configureSecurity(tokens)
                configureSerialization()
                configureStatusPages()
                routing { simulationRoutes(service::findActive, service::create) }
            }
            startApplication()
            val outcomes = coroutineScope {
                val start = CompletableDeferred<Unit>()
                val requests = List(3) {
                    async {
                        start.await()
                        client.post("/games") { bearerAuth(token) }.status
                    }
                }
                start.complete(Unit)
                requests.awaitAll()
            }
            assertEquals(1, outcomes.count { it == HttpStatusCode.Created })
            assertEquals(2, outcomes.count { it == HttpStatusCode.Conflict })
        }
        val active = assertNotNull(repository.findActive(owner))
        assertEquals(BigDecimal("10000.00"), active.initialCashUsd)
        assertEquals(active.initialCashUsd, active.cashBalanceUsd)
        assertEquals(1, active.currentDay)
        assertEquals("20", pool.read("""
            SELECT count(*) FROM game_asset_states s
            JOIN assets a ON a.id = s.asset_id
            JOIN game_price_history h USING (simulation_id, asset_id)
            WHERE s.simulation_id = '${active.id}' AND s.price_usd = a.base_price_usd
              AND h.game_day = 0 AND h.price_usd = s.price_usd AND s.status = 'ACTIVE'
              AND s.trend_days_left BETWEEN 3 AND 7 AND abs(s.trend_rate) <= 0.02
        """.trimIndent()))
        assertEquals("1", pool.read("SELECT count(*) FROM simulation_runs WHERE ended_at IS NULL AND user_id = '$owner'"))
        assertEquals(null, pool.read("SELECT final_value_usd FROM simulation_runs WHERE id = '${active.id}'"))
        assertNull(repository.create(owner) { 2L })
        assertEquals(active, repository.findActive(owner))

        assertNull(repository.findActive(other))
        val otherActive = assertNotNull(repository.create(other) { 2L })
        assertEquals(otherActive.copy(progression = null), repository.findActive(other))
        pool.execute("UPDATE simulation_runs SET cash_balance_usd = 0 WHERE id = '${active.id}'")
        assertEquals(active.copy(cashBalanceUsd = BigDecimal("0.00")), repository.findActive(owner))
        assertEquals(archived, pool.read(archivedSql))
        assertEquals("62", pool.read(progressSql))
        val newBeginning = """SELECT ua.unlocked_at::text FROM user_achievements ua JOIN achievements a
            ON a.id = ua.achievement_id WHERE ua.user_id = '$owner' AND a.code = 'NEW_BEGINNING'"""
        val unlockedAt = assertNotNull(pool.read(newBeginning))
        pool.execute("""UPDATE simulation_runs SET status = 'LOST', ended_at = now(),
            final_value_usd = 0, completion_xp = 0 WHERE id = '${active.id}'""")
        assertEquals(0, assertNotNull(repository.create(owner) { 3L }).progression?.gainedXp)
        assertEquals("62", pool.read(progressSql))
        assertEquals(unlockedAt, pool.read(newBeginning))
        assertEquals(achievement, pool.read(achievementSql))

        val failure = assertFailsWith<SQLException> {
            repository.create(UUID.randomUUID()) { 2L }
        }
        assertEquals("23503", failure.sqlState)
    }

    private fun HikariDataSource.execute(sql: String) {
        connection.use { connection ->
            connection.createStatement().use { it.execute(sql) }
        }
    }

    private fun HikariDataSource.read(sql: String): String? =
        connection.use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery(sql).use { rows ->
                    check(rows.next())
                    val value = rows.getString(1)
                    check(!rows.next())
                    value
                }
            }
        }
}

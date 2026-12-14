package com.am24.simulation

import com.am24.AccessTokens
import com.am24.configureSecurity
import com.am24.configureSerialization
import com.am24.configureStatusPages
import com.am24.login.testSigningConfig
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.post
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
    fun `concurrent creation leaves one active run and preserves history and progression`() {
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
                    verifyInitialization(pool)
                }
            } finally {
                adminPool.execute("DROP SCHEMA $schema CASCADE")
            }
        }
    }

    private fun verifyInitialization(pool: HikariDataSource) {
        val owner = UUID.randomUUID()
        val other = UUID.randomUUID()
        pool.execute("""
            INSERT INTO users (id, nickname, email, password_hash)
            VALUES ('$owner', 'Owner', 'owner@example.com', 'unused'),
                   ('$other', 'Other', 'other@example.com', 'unused');
            INSERT INTO user_progress (user_id, total_xp) VALUES ('$owner', 42);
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
        val progressSql = "SELECT row_to_json(p)::text FROM user_progress p"
        val achievementSql = "SELECT row_to_json(a)::text FROM user_achievements a"
        val archived = pool.read(archivedSql)
        val progress = pool.read(progressSql)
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
        assertEquals(otherActive, repository.findActive(other))
        pool.execute("UPDATE simulation_runs SET cash_balance_usd = 0 WHERE id = '${active.id}'")
        assertEquals(active.copy(cashBalanceUsd = BigDecimal("0.00")), repository.findActive(owner))
        assertEquals(archived, pool.read(archivedSql))
        assertEquals(progress, pool.read(progressSql))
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

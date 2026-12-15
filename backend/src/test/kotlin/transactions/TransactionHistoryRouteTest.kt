package com.am24.transactions

import com.am24.AccessTokens
import com.am24.configureSecurity
import com.am24.configureSerialization
import com.am24.configureStatusPages
import com.am24.login.testSigningConfig
import com.am24.trading.ExecutedTrade
import com.am24.trading.TradeSide
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import java.sql.SQLException
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TransactionHistoryRouteTest {
    private val tokens = AccessTokens(testSigningConfig())
    private val owner = UUID.randomUUID()
    private val simulation = UUID.randomUUID()
    private val asset = UUID.randomUUID()
    private val executedAt = Instant.parse("2026-12-04T15:00:00.123456Z")
    private val buy = trade(1, TradeSide.BUY)
    private val sell = trade(2, TradeSide.SELL)

    @Test
    fun `returns exact execution strings for BUY and SELL in repository order with default pagination`() = testApplication {
        setup { user, game, limit, offset ->
            assertEquals(simulation, game)
            assertEquals(owner, user)
            assertEquals(20, limit)
            assertEquals(0, offset)
            TransactionHistoryPage(simulation, limit, offset, listOf(sell, buy))
        }

        val response = history("?userId=${UUID.randomUUID()}&simulationId=$simulation")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("no-store", response.headers[HttpHeaders.CacheControl])
        assertEquals(Json.parseToJsonElement("""
            {"simulationId":"$simulation","limit":20,"offset":0,
             "transactions":[${expectedTrade(sell)},${expectedTrade(buy)}]}
        """.trimIndent()), Json.parseToJsonElement(response.bodyAsText()))
    }

    @Test
    fun `passes the authenticated user and custom pagination to retrieval`() = testApplication {
        val otherUser = UUID.randomUUID()
        val otherSimulation = UUID.randomUUID()
        setup { user, game, limit, offset ->
            assertEquals(null, game)
            assertEquals(100, limit)
            assertEquals(Int.MAX_VALUE, offset)
            val active = when (user) {
                owner -> simulation
                otherUser -> otherSimulation
                else -> error("Unexpected user")
            }
            TransactionHistoryPage(active, limit, offset, emptyList())
        }
        for ((user, expectedSimulation) in listOf(owner to simulation, otherUser to otherSimulation)) {
            val response = history("?limit=100&offset=2147483647&userId=$owner", token(user))
            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals("no-store", response.headers[HttpHeaders.CacheControl])
            assertEquals(
                Json.parseToJsonElement("""{"simulationId":"$expectedSimulation","limit":100,"offset":2147483647,"transactions":[]}"""),
                Json.parseToJsonElement(response.bodyAsText()),
            )
        }
    }

    @Test
    fun `returns an empty array when an active simulation has no trades`() = testApplication {
        setup { _, _, limit, offset -> TransactionHistoryPage(simulation, limit, offset, emptyList()) }
        val response = history("?limit=%30%31")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(
            Json.parseToJsonElement("""{"simulationId":"$simulation","limit":1,"offset":0,"transactions":[]}"""),
            Json.parseToJsonElement(response.bodyAsText()),
        )
    }

    @Test
    fun `rejects invalid pagination before retrieval`() = testApplication {
        setup { _, _, _, _ -> error("Unexpected retrieval") }
        for (query in listOf(
            "limit", "limit=", "limit=0", "limit=101", "limit=1&limit=1", "limit=1&%6cimit=2",
            "limit=1.0", "limit=%2B1", "limit=+1",
            "limit=%201", "limit=%EF%BC%91", "limit=2147483648",
            "offset", "offset=", "offset=-1", "offset=2147483648", "offset=1e2",
            "offset=0&offset=1", "offset=" + "9".repeat(40),
        )) {
            val response = history("?$query")
            assertEquals(HttpStatusCode.BadRequest, response.status, query)
            assertEquals(
                Json.parseToJsonElement("""{"error":"Invalid pagination","code":"INVALID_PAGINATION"}"""),
                Json.parseToJsonElement(response.bodyAsText()),
                query,
            )
        }
    }

    @Test
    fun `rejects raw query forms that the test client can normalize`() {
        for (query in listOf("limit=1&limit", "limit=&limit=1", "offset=%ZZ", "limit=1&offset")) {
            assertNull(parsePagination(query), query)
        }
    }

    @Test
    fun `returns a no-store 404 when no active simulation exists`() = testApplication {
        setup { _, _, _, _ -> null }
        val response = history()
        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals("no-store", response.headers[HttpHeaders.CacheControl])
        assertEquals(
            Json.parseToJsonElement("""{"error":"Active simulation not found"}"""),
            Json.parseToJsonElement(response.bodyAsText()),
        )
    }

    @Test
    fun `rejects missing invalid and expired tokens before retrieval`() = testApplication {
        setup { _, _, _, _ -> error("Unexpected retrieval") }
        val expired = token(owner, Instant.now().minusSeconds(901))
        for (credential in listOf(null, "invalid", expired)) {
            val response = history(credential = credential)
            assertEquals(HttpStatusCode.Unauthorized, response.status)
            assertTrue(response.headers[HttpHeaders.WWWAuthenticate]?.startsWith("Bearer") == true)
        }
    }

    @Test
    fun `returns the standard server error without database details`() = testApplication {
        setup { _, _, _, _ -> throw SQLException("Private database details") }
        val response = history()
        assertEquals(HttpStatusCode.InternalServerError, response.status)
        assertEquals("500: Internal server error", response.bodyAsText())
    }

    private fun ApplicationTestBuilder.setup(findActivePage: suspend (UUID, UUID?, Int, Int) -> TransactionHistoryPage?) {
        environment { config = MapApplicationConfig() }
        application {
            configureSecurity(tokens)
            configureSerialization()
            configureStatusPages()
            routing { transactionHistoryRoutes(findActivePage) }
        }
    }

    private suspend fun ApplicationTestBuilder.history(query: String = "", credential: String? = token()) =
        client.get("/transactions$query") {
            if (credential != null) bearerAuth(credential)
        }

    private fun token(user: UUID = owner, issuedAt: Instant = Instant.now()) =
        tokens.issue(user, UUID.randomUUID(), issuedAt)

    private fun trade(id: Long, side: TradeSide) = TransactionHistoryEntry(
        ExecutedTrade(
            UUID(0, id), UUID.randomUUID(), simulation, asset, side,
            BigDecimal("1.25"), BigDecimal("2E+1"), BigDecimal("25"), BigDecimal("0.06"),
            if (side == TradeSide.SELL) BigDecimal("1.00") else null, executedAt, 1,
        ),
        "AAPL", "Apple",
    )

    private fun expectedTrade(entry: TransactionHistoryEntry) = """
        {"transactionId":"${entry.trade.transactionId}","clientRequestId":"${entry.trade.clientRequestId}",
         "simulationId":"$simulation","assetId":"$asset","ticker":"AAPL","name":"Apple",
         "side":"${entry.trade.side}","quantity":"1.250000","unitPriceUsd":"20.00",
         "grossAmountUsd":"25.00","feeUsd":"0.06","gameDay":1,
         "realizedPnlUsd":${if (entry.trade.side == TradeSide.SELL) "\"1.00\"" else "null"},"executedAt":"2026-12-04T15:00:00.123456Z"}
    """.trimIndent()
}

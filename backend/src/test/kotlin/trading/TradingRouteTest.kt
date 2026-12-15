package com.am24.trading

import com.am24.AccessTokens
import com.am24.configureSecurity
import com.am24.configureSerialization
import com.am24.configureStatusPages
import com.am24.login.testSigningConfig
import com.am24.progression.ProgressionAward
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal
import java.sql.SQLException
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TradingRouteTest {
    private val tokens = AccessTokens(testSigningConfig())
    private val owner = UUID.randomUUID()
    private val simulation = UUID.randomUUID()
    private val asset = UUID.randomUUID()
    private val request = UUID.randomUUID()
    private val transaction = UUID.randomUUID()
    private val executedAt = Instant.parse("2026-12-04T15:00:00.123456Z")

    @Test
    fun `BUY and SELL return the persisted transaction with exact decimal strings`() = testApplication {
        setup { user, command ->
            assertEquals(owner, user)
            assertEquals(TradeCommand(request, simulation, asset, command.side, BigDecimal("0.125000"), 1), command)
            TradeExecution(persisted(command.side), replayed = false)
        }

        for (side in TradeSide.entries) {
            val response = client.trade(body(side = side.name))
            assertEquals(HttpStatusCode.Created, response.status)
            assertEquals("no-store", response.headers[HttpHeaders.CacheControl])
            assertEquals(expectedResponse(side), Json.parseToJsonElement(response.bodyAsText()))
        }
    }

    @Test
    fun `identical replay returns the original transaction with 200`() = testApplication {
        var original: TradeCommand? = null
        setup { _, command ->
            val replayed = original != null
            if (replayed) assertEquals(original, command)
            original = command
            TradeExecution(persisted(command.side), replayed, ProgressionAward(emptyList(), 0, 2, 2, 120))
        }

        val created = client.trade()
        val replay = client.trade(body(quantity = "\"0.1250000\""))
        assertEquals(HttpStatusCode.Created, created.status)
        assertEquals(HttpStatusCode.OK, replay.status)
        assertEquals("no-store", replay.headers[HttpHeaders.CacheControl])
        val data = Json.parseToJsonElement(replay.bodyAsText()).jsonObject
        assertEquals(expectedResponse(TradeSide.BUY).jsonObject, data - "progression")
        assertEquals(120, data.getValue("progression").jsonObject.getValue("totalXp").jsonPrimitive.content.toInt())
        assertEquals(created.bodyAsText(), replay.bodyAsText())
    }

    @Test
    fun `rejects malformed requests before execution`() = testApplication {
        setup()

        val malformedBodies = listOf(
            "", "{", "{}", "[]", "null",
            body().replace(",\"quantity\":\"0.125\"", ""),
            body().replace(request.toString(), "1-2-3-4-5"),
            body().replace(simulation.toString(), "invalid"),
            body().replace(asset.toString(), "invalid"),
            body().substringBeforeLast(",") + "}",
            body().dropLast(2) + "0}",
            body().dropLast(2) + "61}",
            body().dropLast(2) + "\"1\"}",
            body(side = "buy"), body(side = "LIMIT"),
            body().dropLast(1) + ",\"userId\":\"$owner\"}",
            body().dropLast(1) + ",\"unitPriceUsd\":\"1.00\"}",
        )
        for (json in malformedBodies) {
            val response = client.trade(json)
            assertEquals(HttpStatusCode.BadRequest, response.status, json)
            assertError("INVALID_REQUEST", response.bodyAsText())
        }
        val wrongContentType = client.trade(type = ContentType.Text.Plain)
        assertEquals(HttpStatusCode.BadRequest, wrongContentType.status)
        assertError("INVALID_REQUEST", wrongContentType.bodyAsText())
    }

    @Test
    fun `rejects invalid decimal syntax and unsupported quantity precision before execution`() = testApplication {
        setup()

        for (quantity in listOf("0.125", "null", "true", "[]", "{}", "\"0\"", "\"-0.1\"", "\"+1\"",
            "\"1e-2\"", "\" 1\"", "\"1.\"", "\".1\"", "\"1,1\"", "\"\"")) {
            val response = client.trade(body(quantity = quantity))
            assertEquals(HttpStatusCode.BadRequest, response.status, quantity)
            assertError("INVALID_QUANTITY", response.bodyAsText())
        }
        for (quantity in listOf("1.0000001", "0.0000001", "10000000000000000000000")) {
            val response = client.trade(body(quantity = "\"$quantity\""))
            assertEquals(HttpStatusCode.BadRequest, response.status, quantity)
            assertError("UNSUPPORTED_PRECISION", response.bodyAsText())
        }
    }

    @Test
    fun `rejects missing invalid and expired access tokens`() = testApplication {
        setup()
        for (credential in listOf(null, "invalid", token(issuedAt = Instant.now().minusSeconds(901)))) {
            val response = client.trade(credential = credential)
            assertEquals(HttpStatusCode.Unauthorized, response.status)
            assertTrue(response.headers[HttpHeaders.WWWAuthenticate]?.startsWith("Bearer") == true)
        }
    }

    @Test
    fun `maps business failures to documented statuses and codes`() = testApplication {
        val cases = mapOf(
            HttpStatusCode.BadRequest to listOf(
                TradeFailure.INVALID_QUANTITY, TradeFailure.UNSUPPORTED_PRECISION,
            ),
            HttpStatusCode.NotFound to listOf(TradeFailure.SIMULATION_NOT_FOUND, TradeFailure.ASSET_NOT_FOUND),
            HttpStatusCode.Conflict to listOf(TradeFailure.STALE_DAY, TradeFailure.SIMULATION_INACTIVE, TradeFailure.IDEMPOTENCY_CONFLICT),
            HttpStatusCode.UnprocessableEntity to listOf(
                TradeFailure.MINIMUM_BUY_AMOUNT, TradeFailure.ASSET_BANKRUPT, TradeFailure.ZERO_GROSS_AMOUNT, TradeFailure.NUMERIC_OVERFLOW,
                TradeFailure.INSUFFICIENT_CASH, TradeFailure.INSUFFICIENT_HOLDINGS,
            ),
        )
        val failures = cases.values.flatten().associateBy { UUID.randomUUID() }
        setup { _, command -> throw TradeValidationException(failures.getValue(command.clientRequestId)) }

        for ((id, failure) in failures) {
            val response = client.trade(body().replace(request.toString(), id.toString()))
            assertEquals(cases.entries.single { failure in it.value }.key, response.status, failure.name)
            assertError(failure.name, response.bodyAsText())
        }
    }

    @Test
    fun `ownership failure conceals whether a simulation exists`() = testApplication {
        val otherUser = UUID.randomUUID()
        setup { user, command ->
            assertEquals(otherUser, user)
            assertEquals(simulation, command.simulationId)
            throw TradeValidationException(TradeFailure.SIMULATION_NOT_FOUND)
        }
        val response = client.trade(credential = token(otherUser))
        assertEquals(HttpStatusCode.NotFound, response.status)
        assertError("SIMULATION_NOT_FOUND", response.bodyAsText())
    }

    @Test
    fun `unexpected and internal input failures return generic server errors`() = testApplication {
        val failures = listOf<() -> Unit>(
            { throw SQLException("Private database details") },
            { throw TradeValidationException(TradeFailure.INVALID_PRICE) },
            { throw TradeValidationException(TradeFailure.INVALID_FINANCIAL_STATE) },
            { calculateTrade(TradeSide.BUY, BigDecimal.ONE, BigDecimal("1E18"), BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ZERO) },
        ).associateBy { UUID.randomUUID() }
        setup { _, command ->
            failures.getValue(command.clientRequestId)()
            TradeExecution(persisted(command.side), replayed = false)
        }

        for (id in failures.keys) {
            val response = client.trade(body().replace(request.toString(), id.toString()))
            assertEquals(HttpStatusCode.InternalServerError, response.status)
            assertEquals("500: Internal server error", response.bodyAsText())
        }
    }

    private fun ApplicationTestBuilder.setup(
        execute: suspend (UUID, TradeCommand) -> TradeExecution = { _, _ -> error("Unexpected trade execution") },
    ) {
        environment { config = MapApplicationConfig() }
        application {
            configureSecurity(tokens)
            configureSerialization()
            configureStatusPages()
            routing { tradingRoutes(execute) }
        }
    }

    private fun token(user: UUID = owner, issuedAt: Instant = Instant.now()) =
        tokens.issue(user, UUID.randomUUID(), issuedAt)

    private suspend fun HttpClient.trade(
        json: String = body(),
        credential: String? = token(),
        type: ContentType = ContentType.Application.Json,
    ) = post("/trades") {
        if (credential != null) bearerAuth(credential)
        contentType(type)
        setBody(json)
    }

    private fun body(side: String = "BUY", quantity: String = "\"0.125\"") =
        """{"clientRequestId":"$request","simulationId":"$simulation","assetId":"$asset","side":"$side","quantity":$quantity,"expectedDay":1}"""

    private fun persisted(side: TradeSide) = ExecutedTrade(
        transaction, request, simulation, asset, side, BigDecimal("0.125"), BigDecimal("200.01"),
        BigDecimal("25.00"), BigDecimal("0.06"), if (side == TradeSide.SELL) BigDecimal("2.10") else null, executedAt, 1,
    )

    private fun expectedResponse(side: TradeSide) = Json.parseToJsonElement(
        """
        {
          "transactionId":"$transaction", "clientRequestId":"$request", "simulationId":"$simulation",
          "assetId":"$asset", "side":"$side", "quantity":"0.125000", "unitPriceUsd":"200.01",
          "grossAmountUsd":"25.00", "feeUsd":"0.06", "gameDay":1,
          "realizedPnlUsd":${if (side == TradeSide.SELL) "\"2.10\"" else "null"}, "executedAt":"$executedAt"
        }
        """.trimIndent(),
    )

    private fun assertError(code: String, body: String) {
        val json = Json.parseToJsonElement(body).jsonObject
        assertEquals(code, json.getValue("code").jsonPrimitive.content)
        assertTrue(json.getValue("error").jsonPrimitive.content.isNotBlank())
    }
}

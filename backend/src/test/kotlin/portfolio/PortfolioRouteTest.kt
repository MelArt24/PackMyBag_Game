package com.am24.portfolio

import com.am24.AccessTokens
import com.am24.configureSecurity
import com.am24.configureSerialization
import com.am24.configureStatusPages
import com.am24.login.testSigningConfig
import com.am24.portfolio.QuoteStatus
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.math.BigDecimal
import java.sql.SQLException
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PortfolioRouteTest {
    private val tokens = AccessTokens(testSigningConfig())
    private val owner = UUID.randomUUID()
    private val simulation = UUID.randomUUID()
    private val apple = UUID.randomUUID()
    private val microsoft = UUID.randomUUID()
    private val quotedAt = Instant.parse("2026-12-04T15:00:00.123456Z")
    private val valuedAt = Instant.parse("2026-12-04T15:00:01.654321Z")
    private val firstHolding = PortfolioHolding(
        PortfolioPosition(apple, "AAPL", "Apple", BigDecimal("0.125"), BigDecimal("200")),
        BigDecimal("199.1234567890"), BigDecimal("25"), BigDecimal("24.89"), BigDecimal("-0.11"),
        BigDecimal("-0.44"), quotedAt, QuoteStatus.FRESH,
    )
    private val secondHolding = PortfolioHolding(
        PortfolioPosition(microsoft, "MSFT", "Microsoft", BigDecimal("1E-12"), BigDecimal("300")),
        BigDecimal("300"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null, quotedAt, QuoteStatus.FRESH,
    )
    private val complete = Portfolio(
        simulation, BigDecimal("1E+3"), BigDecimal("975"), BigDecimal("24.89"), BigDecimal("999.89"),
        BigDecimal("-0.11"), BigDecimal("-0.01"), ValuationStatus.COMPLETE, valuedAt,
        listOf(firstHolding, secondHolding),
    )

    @Test
    fun `returns the authenticated user's portfolio with exact strings and ordered flattened holdings`() = testApplication {
        setup { user ->
            assertEquals(owner, user)
            complete
        }

        val response = client.portfolio(path = "/portfolio?userId=${UUID.randomUUID()}&simulationId=${UUID.randomUUID()}")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("no-store", response.headers[HttpHeaders.CacheControl])
        assertEquals(
            Json.parseToJsonElement(
                """
                {
                  "simulationId":"$simulation", "initialCashUsd":"1000.00", "cashBalanceUsd":"975.00",
                  "holdingsValueUsd":"24.89", "totalValueUsd":"999.89", "totalPnlUsd":"-0.11",
                  "totalPnlPct":"-0.01", "valuationStatus":"COMPLETE", "valuedAt":"2026-12-04T15:00:01.654321Z",
                  "holdings":[
                    {
                      "assetId":"$apple", "ticker":"AAPL", "name":"Apple", "quantity":"0.125000000000",
                      "averageCostUsd":"200.0000000000", "costBasisUsd":"25.00", "currentPriceUsd":"199.1234567890",
                      "marketValueUsd":"24.89", "unrealizedPnlUsd":"-0.11", "unrealizedPnlPct":"-0.44",
                      "quotedAt":"2026-12-04T15:00:00.123456Z", "quoteStatus":"FRESH"
                    },
                    {
                      "assetId":"$microsoft", "ticker":"MSFT", "name":"Microsoft", "quantity":"0.000000000001",
                      "averageCostUsd":"300.0000000000", "costBasisUsd":"0.00", "currentPriceUsd":"300.0000000000",
                      "marketValueUsd":"0.00", "unrealizedPnlUsd":"0.00", "unrealizedPnlPct":null,
                      "quotedAt":"2026-12-04T15:00:00.123456Z", "quoteStatus":"FRESH"
                    }
                  ]
                }
                """.trimIndent(),
            ),
            response.json(),
        )
    }

    @Test
    fun `rejects missing invalid and expired tokens before retrieval`() = testApplication {
        setup { error("Unexpected portfolio retrieval") }
        for (credential in listOf(null, "invalid", token(Instant.now().minusSeconds(901)))) {
            val response = client.portfolio(credential)
            assertEquals(HttpStatusCode.Unauthorized, response.status)
            assertTrue(response.headers[HttpHeaders.WWWAuthenticate]?.startsWith("Bearer") == true)
        }
    }

    @Test
    fun `returns 404 with no-store when the user has no active simulation`() = testApplication {
        setup { null }
        val response = client.portfolio()
        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals("no-store", response.headers[HttpHeaders.CacheControl])
        assertEquals(Json.parseToJsonElement("""{"error":"Active simulation not found"}"""), response.json())
    }

    @Test
    fun `returns a complete empty portfolio with total value equal to cash`() = testApplication {
        setup {
            complete.copy(
                cashBalanceUsd = complete.initialCashUsd, holdingsValueUsd = BigDecimal.ZERO,
                totalValueUsd = complete.initialCashUsd, totalPnlUsd = BigDecimal.ZERO,
                totalPnlPct = BigDecimal.ZERO, holdings = emptyList(),
            )
        }
        val response = client.portfolio()
        assertEquals(HttpStatusCode.OK, response.status)
        val json = response.json()
        assertEquals(JsonPrimitive("COMPLETE"), json.getValue("valuationStatus"))
        assertEquals(JsonPrimitive("0.00"), json.getValue("holdingsValueUsd"))
        assertEquals(json.getValue("cashBalanceUsd"), json.getValue("totalValueUsd"))
        assertTrue(json.getValue("holdings").jsonArray.isEmpty())
    }

    @Test
    fun `returns stale quotes and their valuations with 200`() = testApplication {
        setup {
            complete.copy(
                valuationStatus = ValuationStatus.STALE_QUOTES,
                holdings = listOf(firstHolding.copy(quoteStatus = QuoteStatus.STALE), secondHolding),
            )
        }
        val response = client.portfolio()
        assertEquals(HttpStatusCode.OK, response.status)
        val json = response.json()
        assertEquals(JsonPrimitive("STALE_QUOTES"), json.getValue("valuationStatus"))
        assertEquals(JsonPrimitive("999.89"), json.getValue("totalValueUsd"))
        val holding = json.getValue("holdings").jsonArray.first().jsonObject
        assertEquals(JsonPrimitive("STALE"), holding.getValue("quoteStatus"))
        assertEquals(JsonPrimitive("24.89"), holding.getValue("marketValueUsd"))
    }

    @Test
    fun `returns explicit nulls for unavailable values and preserves other holding valuations`() = testApplication {
        setup {
            complete.copy(
                valuationStatus = ValuationStatus.UNAVAILABLE,
                holdingsValueUsd = null, totalValueUsd = null, totalPnlUsd = null, totalPnlPct = null,
                holdings = listOf(firstHolding.copy(
                    quoteStatus = QuoteStatus.UNAVAILABLE,
                    currentPriceUsd = null, marketValueUsd = null, unrealizedPnlUsd = null,
                    unrealizedPnlPct = null, quotedAt = null,
                ), secondHolding),
            )
        }
        val response = client.portfolio()
        assertEquals(HttpStatusCode.OK, response.status)
        val json = response.json()
        assertEquals(JsonPrimitive("UNAVAILABLE"), json.getValue("valuationStatus"))
        for (field in listOf("holdingsValueUsd", "totalValueUsd", "totalPnlUsd", "totalPnlPct")) {
            assertEquals(JsonNull, json.getValue(field), field)
        }
        val holdings = json.getValue("holdings").jsonArray
        val unavailable = holdings[0].jsonObject
        assertEquals(JsonPrimitive("UNAVAILABLE"), unavailable.getValue("quoteStatus"))
        assertEquals(JsonPrimitive("25.00"), unavailable.getValue("costBasisUsd"))
        for (field in listOf("currentPriceUsd", "marketValueUsd", "unrealizedPnlUsd", "unrealizedPnlPct", "quotedAt")) {
            assertEquals(JsonNull, unavailable.getValue(field), field)
        }
        assertEquals(JsonPrimitive("0.00"), holdings[1].jsonObject.getValue("marketValueUsd"))
    }

    @Test
    fun `unexpected failures return the standard server error`() = testApplication {
        setup { throw SQLException("Private database details") }
        val response = client.portfolio()
        assertEquals(HttpStatusCode.InternalServerError, response.status)
        assertEquals("500: Internal server error", response.bodyAsText())
    }

    private fun ApplicationTestBuilder.setup(findActivePortfolio: suspend (UUID) -> Portfolio?) {
        environment { config = MapApplicationConfig() }
        application {
            configureSecurity(tokens)
            configureSerialization()
            configureStatusPages()
            routing { portfolioRoutes(findActivePortfolio) }
        }
    }

    private fun token(issuedAt: Instant = Instant.now()) = tokens.issue(owner, UUID.randomUUID(), issuedAt)

    private suspend fun HttpClient.portfolio(credential: String? = token(), path: String = "/portfolio") = get(path) {
        if (credential != null) bearerAuth(credential)
    }

    private suspend fun HttpResponse.json() = Json.parseToJsonElement(bodyAsText()).jsonObject
}

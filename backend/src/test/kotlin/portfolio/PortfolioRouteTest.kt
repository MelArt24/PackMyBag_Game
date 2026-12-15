package com.am24.portfolio

import com.am24.AccessTokens
import com.am24.configureSecurity
import com.am24.configureSerialization
import com.am24.configureStatusPages
import com.am24.login.testSigningConfig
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
    @Test fun archivedPortfolioUsesAuthenticatedOwnerAndExactDecimals() = testApplication {
        setup { user, game ->
            assertEquals(owner, user)
            assertEquals(simulation, game)
            val holding = PortfolioPosition(apple, "AAPL", "Apple", BigDecimal("0.125"),
                BigDecimal("200"), BigDecimal("199.12"), "ACTIVE")
            calculatePortfolio(PortfolioState(simulation, BigDecimal("1000"), BigDecimal("975"),
                listOf(holding), BigDecimal.ZERO, BigDecimal.ZERO, 4))
        }
        val response = client.portfolio(path = "/portfolio?simulationId=$simulation&userId=${UUID.randomUUID()}")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("no-store", response.headers[HttpHeaders.CacheControl])
        val result = response.json()
        assertEquals(JsonPrimitive("999.89"), result["equityUsd"])
        val holding = result.getValue("holdings").jsonArray.single().jsonObject
        assertEquals(JsonPrimitive("0.125000"), holding["quantity"])
        assertEquals(JsonPrimitive("200.00000000"), holding["averageCostUsd"])
        assertEquals(JsonPrimitive("-0.11"), holding["unrealizedPnlUsd"])
        assertTrue("valuationStatus" !in result && "quoteStatus" !in holding)
    }

    @Test fun emptyPortfolioDefaultsToActiveGame() = testApplication {
        setup { user, game ->
            assertEquals(owner, user)
            assertEquals(null, game)
            calculatePortfolio(PortfolioState(simulation, BigDecimal.TEN, BigDecimal.TEN,
                emptyList(), BigDecimal.ZERO, BigDecimal.ZERO, 1))
        }
        val result = client.portfolio().json()
        assertEquals(JsonPrimitive("10.00"), result["equityUsd"])
        assertTrue(result.getValue("holdings").jsonArray.isEmpty())
    }

    @Test
    fun `rejects missing invalid and expired tokens before retrieval`() = testApplication {
        setup { _, _ -> error("Unexpected portfolio retrieval") }
        for (credential in listOf(null, "invalid", token(Instant.now().minusSeconds(901)))) {
            val response = client.portfolio(credential)
            assertEquals(HttpStatusCode.Unauthorized, response.status)
            assertTrue(response.headers[HttpHeaders.WWWAuthenticate]?.startsWith("Bearer") == true)
        }
    }

    @Test
    fun `returns 404 with no-store when the user has no active simulation`() = testApplication {
        setup { _, _ -> null }
        val response = client.portfolio()
        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals("no-store", response.headers[HttpHeaders.CacheControl])
        assertEquals(Json.parseToJsonElement("""{"error":"Active simulation not found"}"""), response.json())
    }

    @Test
    fun `unexpected failures return the standard server error`() = testApplication {
        setup { _, _ -> throw SQLException("Private database details") }
        val response = client.portfolio()
        assertEquals(HttpStatusCode.InternalServerError, response.status)
        assertEquals("500: Internal server error", response.bodyAsText())
    }

    private fun ApplicationTestBuilder.setup(findPortfolio: suspend (UUID, UUID?) -> Portfolio?) {
        environment { config = MapApplicationConfig() }
        application {
            configureSecurity(tokens)
            configureSerialization()
            configureStatusPages()
            routing { portfolioRoutes(findPortfolio) }
        }
    }

    private fun token(issuedAt: Instant = Instant.now()) = tokens.issue(owner, UUID.randomUUID(), issuedAt)

    private suspend fun HttpClient.portfolio(credential: String? = token(), path: String = "/portfolio") = get(path) {
        if (credential != null) bearerAuth(credential)
    }

    private suspend fun HttpResponse.json() = Json.parseToJsonElement(bodyAsText()).jsonObject
}

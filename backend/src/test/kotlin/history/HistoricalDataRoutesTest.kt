package com.am24.history

import com.am24.AccessTokens
import com.am24.configureSecurity
import com.am24.configureSerialization
import com.am24.configureStatusPages
import com.am24.login.testSigningConfig
import com.am24.portfolio.*
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.routing.Route
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HistoricalDataRoutesTest {
    private val tokens = AccessTokens(testSigningConfig())
    private val owner = UUID.randomUUID()
    private val other = UUID.randomUUID()
    private val simulation = UUID.randomUUID()
    private val session = UUID.randomUUID()

    @Test
    fun portfolioHistoryAuthenticatesAndValidatesBeforeRetrieval() = testApplication {
        setup {
            portfolioHistoryRoutes { _, _ -> error("Unexpected retrieval") }
        }
        for (path in listOf("/portfolio/history")) {
            for (credential in listOf(null, "invalid", token(issuedAt = Instant.now().minusSeconds(901)))) {
                val response = client.get("$path?period=1W") {
                    if (credential != null) bearerAuth(credential)
                }
                assertEquals(HttpStatusCode.Unauthorized, response.status)
                assertTrue(response.headers[HttpHeaders.WWWAuthenticate]?.startsWith("Bearer") == true)
            }
            for (query in listOf("?simulationId", "?simulationId=", "?simulationId=bad",
                "?simulationId=1-1-1-1-1", "?simulationId=$simulation&%73imulationId=$simulation")) {
                val response = client.get(path + query) { bearerAuth(token()) }
                assertEquals(HttpStatusCode.BadRequest, response.status)
                assertEquals(JsonPrimitive("INVALID_SIMULATION_ID"), response.json()["code"])
            }
        }
    }

    @Test fun historyPreservesStoredGameDaysAndRejectsForeignRuns() = testApplication {
        val points = listOf(0, 1, 4).map { PortfolioPoint(it, "500.00", "0.00", "0.00", "500.00") }
        setup {
            portfolioHistoryRoutes { user, game ->
                if (user == owner && (game == null || game == simulation)) PortfolioHistory(simulation.toString(), points)
                else null
            }
        }
        val path = "/portfolio/history?simulationId=$simulation&userId=$owner"
        assertEquals(HttpStatusCode.NotFound, client.get(path) { bearerAuth(token(other)) }.status)
        for (url in listOf("/portfolio/history", path)) {
            val response = client.get(url) { bearerAuth(token()) }
            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals("no-store", response.headers[HttpHeaders.CacheControl])
            assertEquals(points, Json.decodeFromString<PortfolioHistory>(response.bodyAsText()).points)
        }
    }

    @Test
    fun portfolioUnexpectedFailureUsesTheStandardError() = testApplication {
        setup { portfolioHistoryRoutes { _, _ -> error("private details") } }
        val response = client.get("/portfolio/history?period=ALL") { bearerAuth(token()) }
        assertEquals(HttpStatusCode.InternalServerError, response.status)
        assertEquals("500: Internal server error", response.bodyAsText())
    }

    private fun ApplicationTestBuilder.setup(routes: Route.() -> Unit) {
        environment { config = MapApplicationConfig() }
        application {
            configureSerialization()
            configureStatusPages()
            configureSecurity(tokens)
            routing { routes() }
        }
    }

    private fun token(user: UUID = owner, issuedAt: Instant = Instant.now()) = tokens.issue(user, session, issuedAt)
    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject
    private suspend fun HttpResponse.json() = json(bodyAsText())
}

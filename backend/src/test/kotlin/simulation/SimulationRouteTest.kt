package com.am24.simulation

import com.am24.game.config.MarketTrend
import com.am24.progression.ProgressionAward
import com.am24.AccessTokens
import com.am24.configureSecurity
import com.am24.configureSerialization
import com.am24.configureStatusPages
import com.am24.login.testSigningConfig
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SimulationRouteTest {
    private val tokens = AccessTokens(testSigningConfig())
    private val user = UUID.randomUUID()
    private val otherUser = UUID.randomUUID()
    private val simulationId = UUID.randomUUID()

    @Test
    fun `get returns only the authenticated user's active simulation including zero cash`() = testApplication {
        setup(findActive = { owner ->
            if (owner == user) simulation(BigDecimal("10000"), BigDecimal.ZERO) else null
        })

        val active = client.get("/games/active") { bearerAuth(token(user)) }
        assertEquals(HttpStatusCode.OK, active.status)
        assertEquals("no-store", active.headers[HttpHeaders.CacheControl])
        assertJson(responseJson("10000.00", "0.00"), active.bodyAsText())

        val missing = client.get("/games/active") { bearerAuth(token(otherUser)) }
        assertEquals(HttpStatusCode.NotFound, missing.status)
        assertEquals("no-store", missing.headers[HttpHeaders.CacheControl])
        assertJson("""{"error":"Active game not found"}""", missing.bodyAsText())
    }

    @Test
    fun `create uses authenticated owner and returns only public fields`() = testApplication {
        setup(create = { owner ->
            assertEquals(user, owner)
            simulation(BigDecimal("10000")).copy(progression = ProgressionAward(emptyList(), 0, 2, 2, 120))
        })
        val result = client.create()
        assertEquals(HttpStatusCode.Created, result.status)
        assertEquals("no-store", result.headers[HttpHeaders.CacheControl])
        val expected = responseJson("10000.00", "10000.00").dropLast(1) +
            ""","progression":{"newlyUnlockedAchievements":[],"gainedXp":0,"previousLevel":2,"level":2,"totalXp":120}}"""
        assertJson(expected, result.bodyAsText())
    }

    @Test
    fun `both routes challenge missing invalid and expired tokens`() = testApplication {
        setup()
        for (credential in listOf(null, "invalid", token(user, Instant.now().minusSeconds(901)))) {
            val get = client.get("/games/active") {
                if (credential != null) bearerAuth(credential)
            }
            val post = client.create(credential)
            for (response in listOf(get, post)) {
                assertEquals(HttpStatusCode.Unauthorized, response.status)
                assertTrue(response.headers[HttpHeaders.WWWAuthenticate]?.startsWith("Bearer") == true)
            }
        }
    }

    @Test
    fun `create reports an active simulation conflict and unexpected failures separately`() = testApplication {
        var first = true
        setup(create = {
            if (!first) error("Unexpected database failure")
            first = false
            null
        })
        val conflict = client.create()
        assertEquals(HttpStatusCode.Conflict, conflict.status)
        assertJson("""{"error":"Active game already exists"}""", conflict.bodyAsText())

        val failure = client.create()
        assertEquals(HttpStatusCode.InternalServerError, failure.status)
        assertEquals("500: Internal server error", failure.bodyAsText())
    }

    private fun ApplicationTestBuilder.setup(
        findActive: suspend (UUID) -> Simulation? = { error("Unexpected lookup") },
        create: suspend (UUID) -> Simulation? = { error("Unexpected creation") },
    ) {
        environment { config = MapApplicationConfig() }
        application {
            configureSecurity(tokens)
            configureSerialization()
            configureStatusPages()
            routing { simulationRoutes(findActive, create) }
        }
    }

    private fun token(owner: UUID, issuedAt: Instant = Instant.now()): String =
        tokens.issue(owner, UUID.randomUUID(), issuedAt)

    private suspend fun HttpClient.create(credential: String? = token(user)) = post("/games") {
        if (credential != null) bearerAuth(credential)
    }

    private fun simulation(initial: BigDecimal, cash: BigDecimal = initial) =
        Simulation(simulationId, initial, cash, 1, "ACTIVE", MarketTrend.BULL)

    private fun responseJson(initial: String, cash: String) =
        """{"id":"$simulationId","initialCashUsd":"$initial","cashBalanceUsd":"$cash",
            "currentDay":1,"maxDays":60,"status":"ACTIVE","difficulty":"BEGINNER",
            "marketTrend":"BULL","targetEquityUsd":"20000.00"}"""

    private fun assertJson(expected: String, actual: String) {
        assertEquals(Json.parseToJsonElement(expected), Json.parseToJsonElement(actual))
    }
}

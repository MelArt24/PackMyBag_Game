package com.am24.progression

import com.am24.AccessTokens
import com.am24.configureSecurity
import com.am24.configureSerialization
import com.am24.configureStatusPages
import com.am24.login.testSigningConfig
import io.ktor.client.request.*
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.*
import io.ktor.server.auth.authenticate
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.*
import java.time.Instant
import java.util.UUID
import kotlin.test.*

class ProgressionRoutesTest {
    private val tokens = AccessTokens(testSigningConfig())
    private val owner = UUID.randomUUID()
    private val other = UUID.randomUUID()
    private val session = UUID.randomUUID()
    private val createdAt = Instant.parse("2026-12-01T09:00:00.123Z")
    private val store = FakeStore()

    @Test
    fun profileReturnsExactNumericFieldsForAnAccountWithoutSimulation() = testApplication {
        setup()
        val response = client.get("/profile?userId=$other") { bearerAuth(token()) }
        response.checkStatus(HttpStatusCode.OK)
        assertEquals(json("""
            {"userId":"$owner","nickname":"Investor","email":"investor@example.test","createdAt":"$createdAt",
             "totalXp":0,"level":1,"currentLevelMinXp":0,"nextLevelMinXp":100,"xpIntoLevel":0,
             "xpToNextLevel":100,"xpRequiredForLevel":100,"levelProgress":0.0,
             "unlockedAchievements":0,"totalAchievements":10}
        """), response.json())
    }

    @Test
    fun readsReturnStoredProgressionForTheAuthenticatedAccount() = testApplication {
        store.unlocked = setOf(AchievementCode.NEW_BEGINNING)
        store.xp = 100
        setup()
        val response = client.get("/achievements") { bearerAuth(token()) }
        response.checkStatus(HttpStatusCode.OK)
        val catalog = response.json().getValue("achievements").jsonArray
        assertEquals(AchievementCode.entries.map { it.name }.sorted(),
            catalog.map { it.jsonObject.getValue("code").jsonPrimitive.content })
        val achievement = catalog.single { it.jsonObject["code"] == JsonPrimitive("NEW_BEGINNING") }
        assertEquals(JsonPrimitive(createdAt.toString()), achievement.jsonObject["unlockedAt"])
        assertEquals(JsonPrimitive(true), achievement.jsonObject["isUnlocked"])

        val profile = client.get("/profile") { bearerAuth(token()) }
        profile.checkStatus(HttpStatusCode.OK)
        assertEquals(JsonPrimitive(100), profile.json()["totalXp"])
        assertEquals(JsonPrimitive(2), profile.json()["level"])
        assertEquals(JsonPrimitive(0.0), profile.json()["levelProgress"])
        assertEquals(JsonPrimitive(1), profile.json()["unlockedAchievements"])
        assertEquals(JsonPrimitive(10), profile.json()["totalAchievements"])

        val otherResponse = client.get("/achievements?userId=$owner") { bearerAuth(token(other)) }
        otherResponse.checkStatus(HttpStatusCode.OK)
        assertTrue(otherResponse.json().getValue("achievements").jsonArray.all {
            it.jsonObject["isUnlocked"] == JsonPrimitive(false)
        })
    }

    @Test
    fun clientCannotSubmitProgressionEvents() = testApplication {
        setup()
        assertEquals(HttpStatusCode.NotFound, client.post("/progression/events") { bearerAuth(token()) }.status)
    }

    @Test
    fun allEndpointsChallengeMissingInvalidAndExpiredTokensWithNoStore() = testApplication {
        setup()
        for (token in listOf(null, "invalid", token(issuedAt = Instant.now().minusSeconds(3600)))) {
            val responses = listOf(
                client.get("/profile") { token?.let { bearerAuth(it) } },
                client.get("/achievements") { token?.let { bearerAuth(it) } },
            )
            for (response in responses) {
                response.checkStatus(HttpStatusCode.Unauthorized)
                assertTrue(response.headers[HttpHeaders.WWWAuthenticate].orEmpty().startsWith("Bearer"))
            }
        }
        assertNull(client.get("/unrelated") { bearerAuth(token()) }.headers[HttpHeaders.CacheControl])
    }

    @Test
    fun unexpectedErrorsUseStandardResponseWithoutLeakingDetails() = testApplication {
        setup(read = { error("private SQL details") })
        val responses = listOf(
            client.get("/profile") { bearerAuth(token()) },
            client.get("/achievements") { bearerAuth(token()) },
        )
        for (response in responses) {
            response.checkStatus(HttpStatusCode.InternalServerError)
            assertEquals("500: Internal server error", response.bodyAsText())
        }
    }

    private fun ApplicationTestBuilder.setup(
        read: suspend (UUID) -> AccountProgression = store::read,
    ) {
        environment { config = MapApplicationConfig() }
        application {
            configureSerialization()
            configureStatusPages()
            configureSecurity(tokens)
            routing {
                authenticate { get("/unrelated") { call.respondText("OK") } }
                progressionRoutes(read)
            }
        }
    }

    private fun token(user: UUID = owner, issuedAt: Instant = Instant.now()) = tokens.issue(user, session, issuedAt)

    private fun HttpResponse.checkStatus(expected: HttpStatusCode, message: String? = null) {
        assertEquals(expected, status, message)
        assertEquals("no-store", headers[HttpHeaders.CacheControl], message)
    }

    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject
    private suspend fun HttpResponse.json() = json(bodyAsText())

    private inner class FakeStore {
        var unlocked = emptySet<AchievementCode>()
        var xp = 0

        fun read(userId: UUID): AccountProgression {
            val achievements = AchievementCode.entries.map {
                Achievement(it.name, it.name, "", 20, "", null,
                    createdAt.takeIf { _ -> userId == owner && it in unlocked })
            }
            return AccountProgression(userId, "Investor", "investor@example.test", createdAt,
                calculateLevelProgress(if (userId == owner) xp else 0), achievements)
        }
    }
}

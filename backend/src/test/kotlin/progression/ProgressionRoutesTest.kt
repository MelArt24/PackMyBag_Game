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
    private val engine = AchievementEngine(store)

    @Test
    fun profileReturnsExactNumericFieldsForAnAccountWithoutSimulation() = testApplication {
        setup()
        val response = client.get("/profile?userId=$other") { bearerAuth(token()) }
        response.checkStatus(HttpStatusCode.OK)
        assertEquals(json("""
            {"userId":"$owner","nickname":"Investor","email":"investor@example.test","createdAt":"$createdAt",
             "totalXp":0,"level":1,"currentLevelMinXp":0,"nextLevelMinXp":100,"xpIntoLevel":0,
             "xpToNextLevel":100,"xpRequiredForLevel":100,"levelProgress":0.0,
             "unlockedAchievements":0,"totalAchievements":3}
        """), response.json())
    }

    @Test
    fun readsRefreshAchievementsAndUseTheSameVisibleCatalogForCounts() = testApplication {
        store.unlock(owner, setOf(AchievementCode.FIRST_STEPS))
        store.inactive += AchievementCode.FIRST_STEPS
        store.activity = AccountActivity(hasSimulation = true, buys = 0, sells = 0)
        setup()
        val response = client.get("/achievements") { bearerAuth(token()) }
        response.checkStatus(HttpStatusCode.OK)
        val catalog = response.json().getValue("achievements").jsonArray
        assertEquals(listOf("ACCOUNT_OPENED", "FIRST_STEPS", "LONG_VIEW"),
            catalog.map { it.jsonObject.getValue("code").jsonPrimitive.content })
        assertEquals(json("""
            {"code":"LONG_VIEW","name":"Long View","description":"View a nonempty one-year asset price chart.",
             "xpReward":20,"iconKey":"achievement_long_view","unlockedColor":null,"isUnlocked":false,"unlockedAt":null}
        """), catalog.last())
        assertEquals(JsonPrimitive(true), catalog[0].jsonObject["isUnlocked"])
        assertEquals(JsonPrimitive(createdAt.toString()), catalog[1].jsonObject["unlockedAt"])
        assertEquals(JsonPrimitive("#87CFA5"), catalog[1].jsonObject["unlockedColor"])

        val profile = client.get("/profile") { bearerAuth(token()) }
        profile.checkStatus(HttpStatusCode.OK)
        assertEquals(JsonPrimitive(70), profile.json()["totalXp"])
        assertEquals(JsonPrimitive(1), profile.json()["level"])
        assertEquals(JsonPrimitive(0.7), profile.json()["levelProgress"])
        assertEquals(JsonPrimitive(2), profile.json()["unlockedAchievements"])
        assertEquals(JsonPrimitive(3), profile.json()["totalAchievements"])

        val otherResponse = client.get("/achievements?userId=$owner") { bearerAuth(token(other)) }
        otherResponse.checkStatus(HttpStatusCode.OK)
        val otherCatalog = otherResponse.json().getValue("achievements").jsonArray
        assertEquals(2, otherCatalog.size)
        assertTrue(otherCatalog.all { it.jsonObject["isUnlocked"] == JsonPrimitive(false) })
    }

    @Test
    fun profileRefreshReturnsAnExactLevelThreshold() = testApplication {
        store.inactive -= AchievementCode.FIRST_SALE
        store.inactive += AchievementCode.ACCOUNT_OPENED
        store.activity = AccountActivity(hasSimulation = true, buys = 1, sells = 1)
        setup()
        val response = client.get("/profile") { bearerAuth(token()) }
        response.checkStatus(HttpStatusCode.OK)
        val profile = response.json()
        assertEquals(JsonPrimitive(100), profile["totalXp"])
        assertEquals(JsonPrimitive(2), profile["level"])
        assertEquals(JsonPrimitive(100), profile["currentLevelMinXp"])
        assertEquals(JsonPrimitive(300), profile["nextLevelMinXp"])
        assertEquals(JsonPrimitive(0), profile["xpIntoLevel"])
        assertEquals(JsonPrimitive(0.0), profile["levelProgress"])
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
        setup(refresh = { error("private SQL details") })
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
        refresh: suspend (UUID) -> AccountProgression = engine::refresh,
    ) {
        environment { config = MapApplicationConfig() }
        application {
            configureSerialization()
            configureStatusPages()
            configureSecurity(tokens)
            routing {
                authenticate { get("/unrelated") { call.respondText("OK") } }
                progressionRoutes(refresh)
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

    private inner class FakeStore : ProgressionStore {
        private val catalog = listOf(
            Achievement("LONG_VIEW", "Long View", "View a nonempty one-year asset price chart.", 20,
                "achievement_long_view", null, null),
            Achievement("FIRST_STEPS", "First Steps", "Complete your first BUY.", 50,
                "achievement_first_steps", "#87CFA5", null),
            Achievement("ACCOUNT_OPENED", "Account Opened", "Create your first simulation.", 20,
                "achievement_account_opened", "#87CFA5", null),
            Achievement("FIRST_SALE", "First Sale", "Complete your first SELL.", 50,
                "achievement_first_sale", null, null),
            Achievement("REALITY_CHECK", "Reality Check", "Portfolio loss.", 50,
                "achievement_reality_check", null, null),
        )
        var inactive = setOf(AchievementCode.FIRST_SALE, AchievementCode.REALITY_CHECK)
        var activity = AccountActivity(false, 0, 0)
        private val unlocked = mutableMapOf<UUID, MutableSet<String>>()

        override fun readActivity(userId: UUID) = if (userId == owner) activity else AccountActivity(false, 0, 0)

        override fun readProgression(userId: UUID): AccountProgression = synchronized(this) {
            val codes = unlocked[userId].orEmpty()
            val visible = catalog.filter { it.code in codes || AchievementCode.valueOf(it.code) !in inactive }
                .map { if (it.code in codes) it.copy(unlockedAt = createdAt) else it }
            AccountProgression(userId, "Investor", "investor@example.test", createdAt,
                calculateLevelProgress(visible.filter { it.isUnlocked }.sumOf { it.xpReward }), visible)
        }

        override suspend fun unlock(userId: UUID, candidates: Set<AchievementCode>): List<Achievement> =
            synchronized(this) {
                val eligible = (candidates - inactive).map { it.name }.toSet()
                val codes = unlocked.getOrPut(userId) { mutableSetOf() }
                catalog.filter { it.code in eligible && codes.add(it.code) }.map { it.copy(unlockedAt = createdAt) }
            }
    }
}

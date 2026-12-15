package com.am24.ventures

import com.am24.*
import com.am24.login.testSigningConfig
import com.am24.simulation.GameError
import io.ktor.client.request.*
import io.ktor.client.statement.bodyAsText
import io.ktor.http.*
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import java.time.Instant
import java.util.UUID
import kotlin.test.*

class VentureRouteTest {
    @Test fun authenticatedRoutesScopeRequestsAndValidateBodies() = testApplication {
        val tokens = AccessTokens(testSigningConfig())
        val owner = UUID.randomUUID()
        val game = UUID.randomUUID()
        val offer = UUID.randomUUID()
        val request = UUID.randomUUID()
        val token = tokens.issue(owner, UUID.randomUUID(), Instant.now())
        val path = "/games/$game/ventures"
        environment { config = MapApplicationConfig() }
        application {
            configureSecurity(tokens)
            configureSerialization()
            configureStatusPages()
            routing {
                ventureRoutes({ user, id ->
                    if (user != owner || id != game) throw GameError("GAME_NOT_FOUND")
                    Overview(13, "120.00", emptyList(), null, emptyList(), emptyList())
                }, { user, id, order ->
                    assertEquals(owner, user)
                    assertEquals(game, id)
                    assertEquals(Order(request, offer, 13, "100.00".toBigDecimal()), order)
                    Receipt(UUID.randomUUID().toString(), request.toString(), offer.toString(),
                        "CLOUD_NEST", "CloudNest", "ESTABLISHED", 13, 17, "100.00")
                })
            }
        }
        assertEquals(HttpStatusCode.Unauthorized, client.get(path).status)
        assertEquals(HttpStatusCode.Unauthorized, client.post("$path/invest").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/games/${UUID.randomUUID()}/ventures") {
            bearerAuth(token)
        }.status)
        val view = client.get(path) { bearerAuth(token) }
        assertEquals(HttpStatusCode.OK, view.status)
        assertEquals("no-store", view.headers[HttpHeaders.CacheControl])
        suspend fun submit(day: String) = client.post("$path/invest") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"clientRequestId":"$request","offerId":"$offer","expectedDay":$day,"amountUsd":"100"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, submit("\"13\"").status)
        val receipt = submit("13")
        assertEquals(HttpStatusCode.OK, receipt.status)
        assertContains(receipt.bodyAsText(), "maturityDay")
    }
}

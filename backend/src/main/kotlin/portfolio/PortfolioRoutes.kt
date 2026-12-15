package com.am24.portfolio

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.request.queryString
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import java.net.URLDecoder
import java.nio.charset.StandardCharsets.UTF_8
import java.util.UUID

internal fun Route.portfolioRoutes(find: suspend (UUID, UUID?) -> Portfolio?) {
    authenticate {
        get("/portfolio") {
            call.respondForSimulation { owner, game -> find(owner, game)?.toResponse() }
        }
    }
}

internal suspend inline fun <reified T : Any> ApplicationCall.respondForSimulation(
    load: (UUID, UUID?) -> T?,
) {
    response.header(HttpHeaders.CacheControl, "no-store")
    val game = try {
        val ids = request.queryString().splitToSequence('&')
            .filter { URLDecoder.decode(it.substringBefore('='), UTF_8) == "simulationId" }
            .map { URLDecoder.decode(it.substringAfter('=', ""), UTF_8) }.toList()
        require(ids.size <= 1)
        ids.firstOrNull()?.let { raw ->
            UUID.fromString(raw).also { require(it.toString().equals(raw, ignoreCase = true)) }
        }
    } catch (_: IllegalArgumentException) {
        respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid simulationId", "code" to "INVALID_SIMULATION_ID"))
        return
    }
    val owner = UUID.fromString(requireNotNull(principal<JWTPrincipal>()).payload.subject)
    val result = load(owner, game)
    if (result == null) {
        val message = if (game == null) "Active simulation not found" else "Simulation not found"
        respond(HttpStatusCode.NotFound, mapOf("error" to message))
    } else {
        respond(HttpStatusCode.OK, result)
    }
}

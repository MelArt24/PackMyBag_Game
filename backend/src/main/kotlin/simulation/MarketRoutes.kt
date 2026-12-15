package com.am24.simulation

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receiveText
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.util.UUID

@Serializable
private data class NextDayRequest(val clientRequestId: String, val expectedDay: Int)

internal fun String?.asId(): UUID {
    val id = this?.let { runCatching { UUID.fromString(it) }.getOrNull() }
    if (id == null || !id.toString().equals(this, ignoreCase = true)) throw GameError("INVALID_REQUEST")
    return id
}

internal suspend inline fun <reified T : Any> ApplicationCall.marketResponse(
    action: (UUID, UUID) -> T,
) {
    response.header(HttpHeaders.CacheControl, "no-store")
    try {
        respond(action(simulationOwner(), parameters["gameId"].asId()))
    } catch (error: GameError) {
        val status = when (error.code) {
            "GAME_NOT_FOUND", "HISTORY_NOT_FOUND" -> HttpStatusCode.NotFound
            "INVALID_REQUEST", "INVALID_AMOUNT" -> HttpStatusCode.BadRequest
            "INSUFFICIENT_CASH", "INVESTMENT_LIMIT" -> HttpStatusCode.UnprocessableEntity
            else -> HttpStatusCode.Conflict
        }
        respond(status, mapOf("error" to error.code))
    }
}

internal fun Route.marketRoutes(repository: MarketRepository) {
    authenticate {
        post("/games/{gameId}/next-day") {
            call.marketResponse { owner, game ->
                val body = try {
                    Json.decodeFromString<NextDayRequest>(call.receiveText())
                } catch (_: SerializationException) {
                    throw GameError("INVALID_REQUEST")
                }
                repository.next(owner, game, body.clientRequestId.asId(), body.expectedDay)
            }
        }
        get("/games/{gameId}/result") {
            call.marketResponse { owner, game -> repository.result(owner, game) }
        }
        get("/games/{gameId}/market") {
            call.marketResponse { owner, game -> repository.quotes(owner, game) }
        }
        get("/games/{gameId}/market/{assetId}/history") {
            call.marketResponse { owner, game ->
                repository.history(owner, game, call.parameters["assetId"].asId())
            }
        }
    }
}

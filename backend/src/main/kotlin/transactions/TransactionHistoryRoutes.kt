package com.am24.transactions

import com.am24.trading.toResponse
import com.am24.portfolio.respondForSimulation
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.request.queryString
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import java.net.URLDecoder
import java.nio.charset.StandardCharsets.UTF_8
import java.util.UUID

@Serializable
private data class TransactionHistoryResponse(
    val simulationId: String,
    val limit: Int,
    val offset: Int,
    val transactions: List<JsonObject>,
)

internal fun Route.transactionHistoryRoutes(findPage: suspend (UUID, UUID?, Int, Int) -> TransactionHistoryPage?) {
    authenticate {
        get("/transactions") {
            val pagination = parsePagination(call.request.queryString())
            if (pagination == null) {
                call.respond(HttpStatusCode.BadRequest, mapOf(
                    "error" to "Invalid pagination",
                    "code" to "INVALID_PAGINATION",
                ))
                return@get
            }

            call.respondForSimulation { owner, game ->
                findPage(owner, game, pagination.limit, pagination.offset)?.toResponse()
            }
        }
    }
}

internal data class Pagination(val limit: Int, val offset: Int)

internal fun parsePagination(query: String): Pagination? {
    val values = mutableMapOf<String, Int>()
    // Read all occurrences, including bare keys and keys beyond the framework's query parameter cap.
    for (parameter in query.splitToSequence('&')) {
        val name = decodeQueryComponent(parameter.substringBefore('=')) ?: return null
        if (name != "limit" && name != "offset") continue
        if (name in values) return null
        val value = decodeQueryComponent(parameter.substringAfter('=', "")) ?: return null
        if (value.isEmpty() || value.any { it !in '0'..'9' }) return null
        values[name] = value.toIntOrNull() ?: return null
    }
    val limit = values["limit"] ?: 20
    return if (limit in 1..100) Pagination(limit, values["offset"] ?: 0) else null
}

private fun decodeQueryComponent(value: String): String? = try {
    URLDecoder.decode(value, UTF_8)
} catch (_: IllegalArgumentException) {
    null
}

private fun TransactionHistoryPage.toResponse() = TransactionHistoryResponse(
    simulationId = simulationId.toString(),
    limit = limit,
    offset = offset,
    transactions = transactions.map { entry ->
        val execution = Json.encodeToJsonElement(entry.trade.toResponse()).jsonObject
        JsonObject(execution + mapOf("ticker" to JsonPrimitive(entry.ticker), "name" to JsonPrimitive(entry.name)))
    },
)

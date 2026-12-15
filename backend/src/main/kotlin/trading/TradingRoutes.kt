package com.am24.trading

import com.am24.game.config.GameConfig
import com.am24.progression.ProgressionAward
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.ContentConvertException
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.UnsupportedMediaTypeException
import io.ktor.server.request.contentType
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal
import java.util.UUID

private val tradeFields = setOf("clientRequestId", "simulationId", "assetId", "side", "quantity", "expectedDay")
private val plainQuantity = Regex("[0-9]+(?:\\.[0-9]+)?")

@Serializable
internal data class TradeResponse(
    val transactionId: String,
    val clientRequestId: String,
    val simulationId: String,
    val assetId: String,
    val side: String,
    val quantity: String,
    val unitPriceUsd: String,
    val grossAmountUsd: String,
    val feeUsd: String,
    val gameDay: Int,
    val realizedPnlUsd: String?,
    val executedAt: String,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val progression: ProgressionAward? = null,
)

internal fun Route.tradingRoutes(execute: suspend (UUID, TradeCommand) -> TradeExecution) {
    authenticate {
        post("/trades") {
            val userId = UUID.fromString(requireNotNull(call.principal<JWTPrincipal>()).payload.subject)
            val body = call.receiveTradeBody()
            val execution = try {
                val command = body?.toTradeCommand()
                if (command == null) {
                    call.respond(HttpStatusCode.BadRequest, mapOf(
                        "error" to "Invalid trade body, UUID, or side",
                        "code" to "INVALID_REQUEST",
                    ))
                    return@post
                }
                execute(userId, command)
            } catch (failure: TradeValidationException) {
                if (failure.invalidInternalInput) throw failure
                val (status, message) = failure.failure.httpError() ?: throw failure
                call.respond(status, mapOf("error" to message, "code" to failure.failure.name))
                return@post
            }

            val status = if (execution.replayed) HttpStatusCode.OK else HttpStatusCode.Created
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respond(status, execution.trade.toResponse().copy(progression = execution.progression))
        }
    }
}

private suspend fun ApplicationCall.receiveTradeBody(): JsonObject? {
    if (request.contentType().withoutParameters() != ContentType.Application.Json) return null
    return try {
        receive<JsonObject>()
    } catch (_: BadRequestException) {
        null
    } catch (_: ContentConvertException) {
        null
    } catch (_: UnsupportedMediaTypeException) {
        null
    }
}

private fun JsonObject.toTradeCommand(): TradeCommand? {
    if (keys != tradeFields) return null
    val clientRequestId = uuid("clientRequestId") ?: return null
    val simulationId = uuid("simulationId") ?: return null
    val assetId = uuid("assetId") ?: return null
    val side = TradeSide.entries.find { it.name == string("side") } ?: return null
    val expectedDay = (this["expectedDay"] as? JsonPrimitive)?.takeUnless { it.isString }
        ?.content?.toIntOrNull()?.takeIf { it in 1..GameConfig.DURATION_DAYS } ?: return null
    val quantity = string("quantity")?.takeIf(plainQuantity::matches)
        ?: throw TradeValidationException(TradeFailure.INVALID_QUANTITY)
    val normalized = try {
        normalizeTradeQuantity(BigDecimal(quantity))
    } catch (failure: TradeValidationException) {
        if (failure.failure != TradeFailure.NUMERIC_OVERFLOW) throw failure
        throw TradeValidationException(TradeFailure.UNSUPPORTED_PRECISION)
    }
    return TradeCommand(clientRequestId, simulationId, assetId, side, normalized, expectedDay)
}

private fun JsonObject.string(field: String): String? =
    (this[field] as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.uuid(field: String): UUID? {
    val value = string(field) ?: return null
    if (value.length != 36) return null
    return try {
        UUID.fromString(value).takeIf { it.toString().equals(value, ignoreCase = true) }
    } catch (_: IllegalArgumentException) {
        null
    }
}

internal fun ExecutedTrade.toResponse() = TradeResponse(
    transactionId = transactionId.toString(),
    clientRequestId = clientRequestId.toString(),
    simulationId = simulationId.toString(),
    assetId = assetId.toString(),
    side = side.name,
    quantity = quantity.setScale(QUANTITY_SCALE).toPlainString(),
    unitPriceUsd = unitPriceUsd.setScale(MONEY_SCALE).toPlainString(),
    grossAmountUsd = grossAmountUsd.setScale(MONEY_SCALE).toPlainString(),
    feeUsd = feeUsd.setScale(MONEY_SCALE).toPlainString(),
    gameDay = gameDay,
    realizedPnlUsd = realizedPnlUsd?.setScale(MONEY_SCALE)?.toPlainString(),
    executedAt = executedAt.toString(),
)

private fun TradeFailure.httpError(): Pair<HttpStatusCode, String>? = when (this) {
    TradeFailure.INVALID_QUANTITY -> HttpStatusCode.BadRequest to "Quantity must be a positive plain decimal string"
    TradeFailure.UNSUPPORTED_PRECISION -> HttpStatusCode.BadRequest to "Quantity exceeds supported precision"
    TradeFailure.STALE_DAY -> HttpStatusCode.Conflict to "Game day has changed"
    TradeFailure.SIMULATION_NOT_FOUND -> HttpStatusCode.NotFound to "Simulation not found"
    TradeFailure.ASSET_NOT_FOUND -> HttpStatusCode.NotFound to "Asset not found"
    TradeFailure.SIMULATION_INACTIVE -> HttpStatusCode.Conflict to "Simulation is inactive"
    TradeFailure.IDEMPOTENCY_CONFLICT -> HttpStatusCode.Conflict to "Client request ID was already used for a different trade"
    TradeFailure.ASSET_BANKRUPT -> HttpStatusCode.UnprocessableEntity to "Asset is bankrupt"
    TradeFailure.ZERO_GROSS_AMOUNT -> HttpStatusCode.UnprocessableEntity to "Gross amount rounds to zero"
    TradeFailure.NUMERIC_OVERFLOW -> HttpStatusCode.UnprocessableEntity to "Trade exceeds financial capacity"
    TradeFailure.INSUFFICIENT_CASH -> HttpStatusCode.UnprocessableEntity to "Insufficient cash"
    TradeFailure.INSUFFICIENT_HOLDINGS -> HttpStatusCode.UnprocessableEntity to "Insufficient holdings"
    TradeFailure.MINIMUM_BUY_AMOUNT -> HttpStatusCode.UnprocessableEntity to "Minimum gross purchase is USD ${GameConfig.minimumPurchaseUsd}"
    TradeFailure.INVALID_PRICE,
    TradeFailure.INVALID_FINANCIAL_STATE -> null
}

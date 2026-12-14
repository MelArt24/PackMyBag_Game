package com.am24.packmybag.data.trading

import com.am24.packmybag.data.auth.AuthRepositoryImpl
import com.am24.packmybag.data.network.ApiHttpClient
import com.am24.packmybag.data.network.HttpResponse
import java.math.BigDecimal
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

@Serializable
internal enum class TradeSide { BUY, SELL }

@Serializable
internal data class TradeRequest(
    val clientRequestId: String,
    val simulationId: String,
    val assetId: String,
    val side: TradeSide,
    val quantity: String,
)

internal data class TradeExecution(
    val transactionId: String,
    val clientRequestId: String,
    val simulationId: String,
    val assetId: String,
    val side: TradeSide,
    val quantity: BigDecimal,
    val unitPriceUsd: BigDecimal,
    val grossAmountUsd: BigDecimal,
    val feeUsd: BigDecimal,
    val executedAt: String,
)

@Serializable
private data class TradeResponse(
    val transactionId: String,
    val clientRequestId: String,
    val simulationId: String,
    val assetId: String,
    val side: TradeSide,
    val quantity: String,
    val unitPriceUsd: String,
    val grossAmountUsd: String,
    val feeUsd: String,
    val executedAt: String,
)

@Serializable
private data class TradeErrorResponse(val code: String)

internal enum class TradeError(val status: Int) {
    INVALID_REQUEST(400),
    INVALID_QUANTITY(400),
    UNSUPPORTED_PRECISION(400),
    QUANTITY_STEP_MISMATCH(400),
    SIMULATION_NOT_FOUND(404),
    ASSET_NOT_FOUND(404),
    IDEMPOTENCY_CONFLICT(409),
    SIMULATION_INACTIVE(409),
    UNSUPPORTED_ASSET(422),
    ZERO_GROSS_AMOUNT(422),
    NUMERIC_OVERFLOW(422),
    INSUFFICIENT_CASH(422),
    INSUFFICIENT_HOLDINGS(422),
    QUOTE_UNAVAILABLE(503),
    UNKNOWN(0),
}

internal sealed interface TradeResult {
    data class Executed(val trade: TradeExecution) : TradeResult
    data class Rejected(val error: TradeError) : TradeResult
    data object Uncertain : TradeResult
}

internal class TradingApi(
    private val post: suspend (sessionId: String, body: String) -> HttpResponse,
) {
    constructor(http: ApiHttpClient, auth: AuthRepositoryImpl) : this({ sessionId, body ->
        auth.authenticatedRequest(sessionId) { token ->
            http.request("POST", "trades", body, token) { true }
        }
    })

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun execute(sessionId: String, request: TradeRequest): TradeResult {
        val response = post(sessionId, json.encodeToString(request))
        if (response.status == 200 || response.status == 201) {
            val trade = decode<TradeResponse>(response.body)?.toExecution()
            return if (trade != null &&
                trade.clientRequestId == request.clientRequestId &&
                trade.simulationId == request.simulationId &&
                trade.assetId == request.assetId &&
                trade.side == request.side &&
                trade.quantity.compareTo(request.quantity.toBigDecimal()) == 0
            ) TradeResult.Executed(trade) else TradeResult.Uncertain
        }

        val code = decode<TradeErrorResponse>(response.body)?.code
        val error = TradeError.entries.firstOrNull { it.status == response.status && it.name == code }
        return when {
            error != null -> TradeResult.Rejected(error)
            response.status in setOf(400, 404, 409, 415, 422) -> TradeResult.Rejected(TradeError.UNKNOWN)
            else -> TradeResult.Uncertain
        }
    }

    private inline fun <reified T> decode(body: String): T? = try {
        json.decodeFromString<T>(body)
    } catch (_: SerializationException) {
        null
    }

    private fun TradeResponse.toExecution(): TradeExecution? {
        val parsedQuantity = quantity.toBigDecimalOrNull() ?: return null
        val price = unitPriceUsd.toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: return null
        val gross = grossAmountUsd.toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: return null
        val fee = feeUsd.toBigDecimalOrNull()?.takeIf { it.signum() >= 0 } ?: return null
        if (transactionId.isBlank() || executedAt.isBlank()) return null
        return TradeExecution(
            transactionId, clientRequestId, simulationId, assetId, side,
            parsedQuantity, price, gross, fee, executedAt,
        )
    }
}

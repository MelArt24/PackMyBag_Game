package com.am24.packmybag.data.game

import com.am24.packmybag.data.auth.AuthRepositoryImpl
import com.am24.packmybag.data.network.ApiHttpClient
import com.am24.packmybag.data.network.HttpResponse
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

internal class GameApiException(val status: Int, val code: String?) : Exception(code) {
    val uncertain get() = status == 0 || status == 408 || status >= 500
}

internal class GameRepository(
    private val send: suspend (session: String, method: String, path: String, body: String?) -> HttpResponse,
) {
    constructor(http: ApiHttpClient, auth: AuthRepositoryImpl) : this({ session, method, path, body ->
        auth.authenticatedRequest(session) { token ->
            http.request(method, path, body, token, readTimeoutMillis = 20_000) { it != 401 }
        }
    })

    suspend fun active(session: String): Game? = try {
        request<Game>(session, "games/active")
    } catch (failure: GameApiException) {
        if (failure.status == 404 && failure.code == "Active game not found") null else throw failure
    }

    suspend fun create(session: String): Game = request(session, "games", method = "POST", statuses = setOf(201))

    suspend fun nextDay(session: String, game: String, order: NextDayRequest): DailyReport {
        val report = request<DailyReport>(session, "games/$game/next-day", "POST", json.encodeToString(order))
        if (report.gameId != game || report.clientRequestId != order.clientRequestId ||
            report.completedDay != order.expectedDay
        ) throw GameApiException(0, null)
        return report
    }

    suspend fun market(session: String, game: String): List<MarketAsset> =
        request(session, "games/$game/market")

    suspend fun priceHistory(session: String, game: String, asset: String): List<PricePoint> =
        request(session, "games/$game/market/$asset/history")

    suspend fun trade(session: String, order: TradeRequest): TradeExecution {
        val result = request<TradeExecution>(session, "trades", "POST", json.encodeToString(order), setOf(200, 201))
        if (result.clientRequestId != order.clientRequestId || result.simulationId != order.simulationId ||
            result.assetId != order.assetId || result.gameDay != order.expectedDay ||
            result.side != order.side || result.quantity.compareTo(order.quantity) != 0
        ) throw GameApiException(0, null)
        return result
    }

    suspend fun portfolio(session: String, game: String): Portfolio =
        request(session, "portfolio?simulationId=$game")

    suspend fun portfolioHistory(session: String, game: String): PortfolioHistory =
        request(session, "portfolio/history?simulationId=$game")

    suspend fun transactions(session: String, game: String, limit: Int = 20, offset: Int = 0): TransactionPage =
        request(session, "transactions?simulationId=$game&limit=$limit&offset=$offset")

    suspend fun ventures(session: String, game: String): Ventures =
        request(session, "games/$game/ventures")

    suspend fun invest(session: String, game: String, order: InvestRequest): InvestmentReceipt {
        val result = request<InvestmentReceipt>(session, "games/$game/ventures/invest", "POST", json.encodeToString(order))
        if (result.clientRequestId != order.clientRequestId || result.offerId != order.offerId ||
            result.investedDay != order.expectedDay || result.amountUsd.compareTo(order.amountUsd) != 0
        ) throw GameApiException(0, null)
        return result
    }

    suspend fun result(session: String, game: String): GameResult =
        request(session, "games/$game/result")

    private suspend inline fun <reified T> request(
        session: String,
        path: String,
        method: String = "GET",
        body: String? = null,
        statuses: Set<Int> = setOf(200),
    ): T {
        val response = send(session, method, path, body)
        if (response.status !in statuses) {
            val error = try {
                json.decodeFromString<ErrorBody>(response.body)
            } catch (_: SerializationException) {
                null
            }
            throw GameApiException(response.status, error?.code ?: error?.error)
        }
        return try {
            json.decodeFromString<T>(response.body)
        } catch (_: SerializationException) {
            throw GameApiException(0, null)
        }
    }
}

@Serializable
private data class ErrorBody(val error: String? = null, val code: String? = null)

private val json = Json { ignoreUnknownKeys = true }

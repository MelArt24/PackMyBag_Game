package com.am24.packmybag.data.history

import com.am24.packmybag.data.auth.AuthRepositoryImpl
import com.am24.packmybag.data.network.ApiHttpClient
import com.am24.packmybag.data.network.HttpResponse
import com.am24.packmybag.domain.AssetHistory
import com.am24.packmybag.domain.AssetHistoryPoint
import com.am24.packmybag.domain.AssetPeriod
import com.am24.packmybag.domain.AuthException
import com.am24.packmybag.domain.AuthProblem
import com.am24.packmybag.domain.HistoricalDataRepository
import com.am24.packmybag.domain.HistoryException
import com.am24.packmybag.domain.HistoryProblem
import com.am24.packmybag.domain.HistoryTime
import com.am24.packmybag.domain.ObservationType
import com.am24.packmybag.domain.PortfolioHistory
import com.am24.packmybag.domain.PortfolioObservation
import com.am24.packmybag.domain.PortfolioPeriod
import com.am24.packmybag.domain.ValuationStatus
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal class HistoricalDataApi(
    private val get: suspend (sessionId: String, path: String) -> HttpResponse,
) : HistoricalDataRepository {
    constructor(http: ApiHttpClient, auth: AuthRepositoryImpl) : this({ sessionId, path ->
        auth.authenticatedRequest(sessionId) { token ->
            http.request("GET", path, bearer = token, readTimeoutMillis = HISTORY_READ_TIMEOUT_MILLIS) { it != 401 }
        }
    })

    override suspend fun assetHistory(sessionId: String, assetId: String, period: AssetPeriod): AssetHistory {
        val id = try {
            UUID.fromString(assetId).toString().also { require(it.equals(assetId, ignoreCase = true)) }
        } catch (_: IllegalArgumentException) {
            throw HistoryException(HistoryProblem.InvalidAsset)
        }
        return request(
            sessionId,
            "assets/$id/history?period=${period.wire}"
        ) { body ->
            val dto = json.decodeFromString<AssetHistoryDto>(body)
            require(dto.assetId == id && dto.period == period.wire)
            val daily = period == AssetPeriod.MONTH || period == AssetPeriod.YEAR
            AssetHistory(dto.assetId, dto.ticker, period, dto.interval, dto.priceBasis, dto.source,
                Instant.parse(dto.fetchedAt), dto.points.map { point ->
                    val time = if (daily) {
                        HistoryTime.SessionDate(LocalDate.parse(requireNotNull(point.sessionDate)))
                    } else {
                        HistoryTime.Timestamp(Instant.parse(requireNotNull(point.timestamp)))
                    }
                    AssetHistoryPoint(time, point.priceUsd.toBigDecimal())
                })
        }
    }

    override suspend fun portfolioHistory(
        sessionId: String,
        period: PortfolioPeriod
    ): PortfolioHistory =
        request(sessionId, "portfolio/history?period=${period.wire}", portfolio = true) { body ->
            val dto = json.decodeFromString<PortfolioHistoryDto>(body)
            require(dto.period == period.wire)
            PortfolioHistory(dto.simulationId, period, dto.points.map { point ->
                val time = if (point.type == ObservationType.HISTORICAL) {
                    HistoryTime.SnapshotDate(LocalDate.parse(requireNotNull(point.snapshotDate)))
                } else {
                    HistoryTime.Timestamp(Instant.parse(requireNotNull(point.timestamp)))
                }
                PortfolioObservation(point.type, time, point.totalValueUsd?.toBigDecimal(), point.valuationStatus)
            })
        }

    private suspend fun <T> request(
        sessionId: String,
        path: String,
        portfolio: Boolean = false,
        map: (String) -> T,
    ): T {
        try {
            val response = get(sessionId, path)
            if (response.status == 200) return map(response.body)
            val code = runCatching { json.decodeFromString<HistoryErrorDto>(response.body).code }.getOrNull()
            val problem = when {
                response.status == 401 -> HistoryProblem.SessionExpired
                response.status == 404 && portfolio -> HistoryProblem.NoSimulation
                else -> when (code) {
                    "INVALID_ASSET_ID" -> HistoryProblem.InvalidAsset
                    "INVALID_PERIOD" -> HistoryProblem.InvalidPeriod
                    "ASSET_NOT_FOUND" -> HistoryProblem.AssetNotFound
                    "UNSUPPORTED_ASSET" -> HistoryProblem.UnsupportedAsset
                    "HISTORY_PROVIDER_UNAVAILABLE" -> HistoryProblem.ProviderUnavailable
                    "HISTORY_RATE_LIMITED" -> HistoryProblem.RateLimited
                    "HISTORY_TIMEOUT" -> HistoryProblem.Timeout
                    "HISTORY_BUSY" -> HistoryProblem.Busy
                    else -> HistoryProblem.Service
                }
            }
            throw HistoryException(problem, response.retryAfter?.trim()?.toIntOrNull()?.takeIf { it > 0 }?.toLong())
        } catch (failure: AuthException) {
            throw HistoryException(when (failure.problem) {
                AuthProblem.Connection -> HistoryProblem.Connection
                AuthProblem.SessionExpired -> HistoryProblem.SessionExpired
                else -> HistoryProblem.Service
            })
        } catch (_: IllegalArgumentException) {
            throw HistoryException(HistoryProblem.Service)
        } catch (_: DateTimeParseException) {
            throw HistoryException(HistoryProblem.Service)
        }
    }
}

private const val HISTORY_READ_TIMEOUT_MILLIS = 15_000
private val json = Json { ignoreUnknownKeys = true }

@Serializable
private data class HistoryErrorDto(val code: String? = null)

@Serializable
private data class AssetHistoryDto(
    val assetId: String,
    val ticker: String,
    val period: String,
    val interval: String,
    val priceBasis: String,
    val source: String,
    val fetchedAt: String,
    val points: List<AssetPointDto>,
)

@Serializable
private data class AssetPointDto(
    val priceUsd: String,
    val timestamp: String? = null,
    val sessionDate: String? = null,
)

@Serializable
private data class PortfolioHistoryDto(
    val simulationId: String,
    val period: String,
    val points: List<PortfolioPointDto>,
)

@Serializable
private data class PortfolioPointDto(
    val type: ObservationType,
    val totalValueUsd: String?,
    val valuationStatus: ValuationStatus,
    val timestamp: String? = null,
    val snapshotDate: String? = null,
)

package com.am24.packmybag.domain

import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

internal enum class AssetPeriod(val wire: String) {
    DAY("1D"),
    WEEK("1W"),
    MONTH("1M"),
    YEAR("1Y")
}

internal enum class PortfolioPeriod(val wire: String) {
    WEEK("1W"),
    MONTH("1M"),
    YEAR("1Y"),
    ALL("ALL")
}

internal sealed interface HistoryTime {
    data class Timestamp(val instant: Instant) : HistoryTime
    data class SessionDate(val date: LocalDate) : HistoryTime
    data class SnapshotDate(val date: LocalDate) : HistoryTime
}

internal data class AssetHistoryPoint(
    val time: HistoryTime,
    val priceUsd: BigDecimal
)

internal data class AssetHistory(
    val assetId: String,
    val ticker: String,
    val period: AssetPeriod,
    val interval: String,
    val priceBasis: String,
    val source: String,
    val fetchedAt: Instant,
    val points: List<AssetHistoryPoint>,
)

internal enum class ObservationType { INITIAL, HISTORICAL, LIVE }

internal data class PortfolioObservation(
    val type: ObservationType,
    val time: HistoryTime,
    val totalValueUsd: BigDecimal?,
    val valuationStatus: ValuationStatus,
)

internal data class PortfolioHistory(
    val simulationId: String,
    val period: PortfolioPeriod,
    val points: List<PortfolioObservation>,
)

internal interface HistoricalDataRepository {
    suspend fun assetHistory(sessionId: String, assetId: String, period: AssetPeriod): AssetHistory
    suspend fun portfolioHistory(sessionId: String, period: PortfolioPeriod): PortfolioHistory
}

internal enum class HistoryProblem {
    InvalidAsset, InvalidPeriod, AssetNotFound, UnsupportedAsset,
    ProviderUnavailable, RateLimited, Timeout, Busy, NoSimulation, SimulationChanged,
    SessionExpired, Connection, Service,
}

internal class HistoryException(
    val problem: HistoryProblem,
    val retryAfterSeconds: Long? = null,
) : Exception()

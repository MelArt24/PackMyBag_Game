package com.am24.portfolio

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

private val historicalSnapshotZone = ZoneId.of("Europe/Kyiv")

private fun snapshotDate(at: Instant): LocalDate = at.atZone(historicalSnapshotZone).toLocalDate()

internal enum class PortfolioHistoryPeriod(val wireValue: String) {
    WEEK("1W"),
    MONTH("1M"),
    YEAR("1Y"),
    ALL("ALL");

    fun dates(startedAt: Instant, valuedAt: Instant): ClosedRange<LocalDate> {
        val today = snapshotDate(valuedAt)
        val startDate = snapshotDate(startedAt)
        val firstDate = when (this) {
            WEEK -> today.minusDays(6)
            MONTH -> today.minusMonths(1).plusDays(1)
            YEAR -> today.minusYears(1).plusDays(1)
            ALL -> startDate
        }
        return maxOf(startDate, firstDate)..today
    }
}

internal data class PortfolioHistorySnapshot(
    val date: LocalDate,
    val totalValueUsd: BigDecimal?,
    val valuationStatus: ValuationStatus,
)

internal data class PortfolioHistoryRead(
    val state: PortfolioState,
    val startedAt: Instant,
    val live: Portfolio,
    val snapshots: List<PortfolioHistorySnapshot>,
)

internal data class PortfolioHistory(
    val simulationId: UUID,
    val period: PortfolioHistoryPeriod,
    val points: List<PortfolioHistoryPoint>,
)

internal enum class PortfolioHistoryPointType {
    INITIAL,
    HISTORICAL,
    LIVE
}

internal data class PortfolioHistoryPoint(
    val type: PortfolioHistoryPointType,
    val date: LocalDate,
    val timestamp: Instant?,
    val totalValueUsd: BigDecimal?,
    val valuationStatus: ValuationStatus,
)

internal class PortfolioHistoryService(
    private val readActiveHistory: (UUID, PortfolioHistoryPeriod, (PortfolioState) -> Portfolio) -> PortfolioHistoryRead?,
    private val currentPrices: (PortfolioState) -> Map<UUID, BigDecimal>,
    private val clock: Clock = Clock.systemUTC(),
) {
    suspend fun findHistory(userId: UUID, period: PortfolioHistoryPeriod): PortfolioHistory? {
        val history = withContext(Dispatchers.IO) {
            readActiveHistory(userId, period) { state ->
                calculatePortfolio(state, currentPrices(state), clock.instant())
            }
        } ?: return null

        val (state, startedAt, live, snapshots) = history
        val dates = period.dates(startedAt, live.valuedAt)
        val points = buildList {
            if (startedAt <= live.valuedAt && snapshotDate(startedAt) in dates) {
                add(PortfolioHistoryPoint(
                    PortfolioHistoryPointType.INITIAL, snapshotDate(startedAt), startedAt,
                    state.initialCashUsd, ValuationStatus.COMPLETE,
                ))
            }
            for ((date, totalValueUsd, valuationStatus) in snapshots) {
                add(PortfolioHistoryPoint
                    (
                        PortfolioHistoryPointType.HISTORICAL,
                        date,
                        null,
                        totalValueUsd,
                        valuationStatus,
                    )
                )
            }
            if (live.valuedAt >= startedAt) {
                add(PortfolioHistoryPoint(
                    PortfolioHistoryPointType.LIVE, snapshotDate(live.valuedAt), live.valuedAt,
                    live.totalValueUsd, live.valuationStatus,
                ))
            }
        }.sortedWith(compareBy({ it.date }, { it.type }))
        return PortfolioHistory(state.simulationId, period, points)
    }
}

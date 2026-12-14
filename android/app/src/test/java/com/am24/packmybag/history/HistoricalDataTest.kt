package com.am24.packmybag.history

import com.am24.packmybag.data.history.HistoricalDataApi
import com.am24.packmybag.data.network.HttpResponse
import com.am24.packmybag.domain.*
import com.am24.packmybag.presentation.history.HistorySeriesStyle
import com.am24.packmybag.presentation.history.toChart
import com.am24.packmybag.presentation.history.withLivePortfolio
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class HistoricalDataTest {
    private val assetId = "607b2939-a462-4ec6-80b1-77917fcc9ecb"
    private val instant = Instant.parse("2026-12-04T14:30:00.123Z")
    private val day = LocalDate.parse("2026-12-04")
    private val balance = BigDecimal("10000.00")

    @Test
    fun decodesEveryAssetPeriodWithExactPricesAndSeparateTimeTypes() = runBlocking {
        for ((period, interval) in AssetPeriod.entries.zip(listOf("5min", "60min", "daily", "daily"))) {
            val daily = interval == "daily"
            val timeField = if (daily) """"sessionDate":"$day"""" else """"timestamp":"$instant""""
            val api = HistoricalDataApi { session, path ->
                assertEquals("session", session)
                assertEquals("assets/$assetId/history?period=${period.wire}", path)
                HttpResponse(200, """
                    {"assetId":"$assetId","ticker":"AAPL","period":"${period.wire}","interval":"$interval",
                    "priceBasis":"RAW_CLOSE","source":"TIINGO","fetchedAt":"$instant",
                    "points":[{$timeField,"priceUsd":"1234567890.1234567891"}]}
                """.trimIndent())
            }
            val history = api.assetHistory("session", assetId, period)
            assertEquals(interval, history.interval)
            assertEquals("AAPL", history.ticker)
            assertEquals("RAW_CLOSE", history.priceBasis)
            assertEquals("TIINGO", history.source)
            assertEquals(instant, history.fetchedAt)
            assertEquals(BigDecimal("1234567890.1234567891"), history.points.single().priceUsd)
            assertEquals(
                if (daily) HistoryTime.SessionDate(day) else HistoryTime.Timestamp(instant),
                history.points.single().time,
            )
            val point = history.toChart().series.single().points.single()
            assertEquals(history.points.single().priceUsd, point.value)
            if (period == AssetPeriod.DAY) {
                assertEquals("09:30", point.axisLabel)
                assertTrue(history.toChart().description.contains("Session $day"))
            }
        }
    }

    @Test
    fun decodesEveryPortfolioPeriodWithAllTypesAndValuationStatuses() = runBlocking {
        for (period in PortfolioPeriod.entries) {
            val api = HistoricalDataApi { _, path ->
                assertEquals("portfolio/history?period=${period.wire}", path)
                HttpResponse(200, """
                    {"simulationId":"simulation","period":"${period.wire}","points":[
                    {"type":"INITIAL","timestamp":"$instant","totalValueUsd":"10000.00","valuationStatus":"COMPLETE"},
                    {"type":"HISTORICAL","snapshotDate":"$day","totalValueUsd":"10001.01","valuationStatus":"STALE_QUOTES"},
                    {"type":"LIVE","timestamp":"2026-12-04T22:00:00Z","totalValueUsd":null,"valuationStatus":"UNAVAILABLE"}]}
                """.trimIndent())
            }
            val history = api.portfolioHistory("session", period)
            assertEquals("simulation", history.simulationId)
            assertEquals(period, history.period)
            assertEquals(ObservationType.entries, history.points.map { it.type })
            assertEquals(ValuationStatus.entries, history.points.map { it.valuationStatus })
            assertEquals(listOf(balance, BigDecimal("10001.01"), null), history.points.map { it.totalValueUsd })
            assertEquals(HistoryTime.Timestamp(instant), history.points[0].time)
            assertEquals(HistoryTime.SnapshotDate(day), history.points[1].time)
            assertEquals(HistoryTime.Timestamp(Instant.parse("2026-12-04T22:00:00Z")), history.points[2].time)
        }
    }

    @Test
    fun assetChartPreservesEmptySingleAndConstantSeriesAndMissingBars() {
        fun point(minutes: Long) = AssetHistoryPoint(HistoryTime.Timestamp(instant.plusSeconds(minutes * 60)), balance)
        val history = AssetHistory(assetId, "AAPL", AssetPeriod.DAY, "5min", "RAW_CLOSE", "TIINGO", instant, emptyList())
        assertTrue(history.toChart().series.isEmpty())
        val chart = history.copy(points = listOf(point(0), point(5), point(20))).toChart()
        assertEquals(listOf(listOf(0, 1), listOf(2)), chart.series.map { row -> row.points.map { it.x } })
        assertEquals(listOf(balance, balance, balance), chart.series.flatMap { row -> row.points.map { it.value } })
    }

    @Test
    fun portfolioChartKeepsSameDayObservationsAndBreaksAtMissingStaleAndNullSnapshots() {
        val history = PortfolioHistory("simulation", PortfolioPeriod.WEEK, listOf(
            observation(ObservationType.INITIAL, HistoryTime.Timestamp(instant)),
            snapshot(0),
            snapshot(1),
            snapshot(3),
            snapshot(4, ValuationStatus.UNAVAILABLE),
            snapshot(5, ValuationStatus.STALE_QUOTES),
            snapshot(6),
            observation(ObservationType.LIVE, HistoryTime.Timestamp(instant.plusSeconds(6 * 86400))),
        ))
        val chart = history.toChart()
        assertEquals(listOf(listOf(0), listOf(1, 2), listOf(3), listOf(5), listOf(6), listOf(7)),
            chart.series.map { row -> row.points.map { it.x } })
        assertEquals(listOf(HistorySeriesStyle.Initial, HistorySeriesStyle.Regular, HistorySeriesStyle.Regular,
            HistorySeriesStyle.Stale, HistorySeriesStyle.Regular, HistorySeriesStyle.Live), chart.series.map { it.style })
        assertEquals(chart.series[0].points.single().axisLabel, chart.series[1].points.first().axisLabel)
        assertTrue(chart.valuationNotes.any { it.contains("unavailable") })
        assertTrue(history.copy(points = emptyList()).toChart().series.isEmpty())
        assertTrue(history.copy(points = listOf(snapshot(4, ValuationStatus.UNAVAILABLE))).toChart().series.isEmpty())
        assertEquals(1, history.copy(points = listOf(snapshot(0))).toChart().series.single().points.size)
    }

    @Test
    fun freshSimulationAndLiveRefreshUseOnlyCompatibleAuthoritativeValues() {
        val initial = observation(ObservationType.INITIAL, HistoryTime.Timestamp(instant))
        val live = observation(ObservationType.LIVE, HistoryTime.Timestamp(instant.plusSeconds(1)))
        val history = PortfolioHistory("simulation", PortfolioPeriod.WEEK, listOf(initial, live))
        assertEquals(listOf(HistorySeriesStyle.Initial, HistorySeriesStyle.Live), history.toChart().series.map { it.style })

        val newer = instant.plusSeconds(2).toString()
        val portfolio = Portfolio("simulation", balance, balance, BigDecimal.ZERO,
            BigDecimal("10005.01"), null, null, ValuationStatus.STALE_QUOTES, newer, emptyList())
        val updated = history.withLivePortfolio(portfolio)
        assertEquals(initial, updated.points.first())
        assertEquals(portfolio.totalValueUsd, updated.points.last().totalValueUsd)
        assertEquals(HistoryTime.Timestamp(Instant.parse(newer)), updated.points.last().time)
        assertEquals(HistorySeriesStyle.StaleLive, updated.toChart().series.last().style)
        assertEquals(history, history.withLivePortfolio(portfolio.copy(simulationId = "other")))
        assertEquals(history, history.withLivePortfolio(portfolio.copy(valuedAt = instant.toString())))
        assertEquals(history, history.withLivePortfolio(portfolio.copy(valuedAt = "2026-12-04T22:01:00Z")))
        val unavailable = history.withLivePortfolio(portfolio.copy(
            totalValueUsd = null, valuationStatus = ValuationStatus.UNAVAILABLE,
        ))
        assertNull(unavailable.points.last().totalValueUsd)
        assertEquals(HistorySeriesStyle.Initial, unavailable.toChart().series.single().style)
    }

    @Test
    fun mapsDocumentedErrorsAndReadsRetryAfterWithoutExposingTheBody() = runBlocking {
        val codes = mapOf(
            "INVALID_ASSET_ID" to HistoryProblem.InvalidAsset,
            "INVALID_PERIOD" to HistoryProblem.InvalidPeriod,
            "ASSET_NOT_FOUND" to HistoryProblem.AssetNotFound,
            "UNSUPPORTED_ASSET" to HistoryProblem.UnsupportedAsset,
            "HISTORY_PROVIDER_UNAVAILABLE" to HistoryProblem.ProviderUnavailable,
            "HISTORY_RATE_LIMITED" to HistoryProblem.RateLimited,
            "HISTORY_TIMEOUT" to HistoryProblem.Timeout,
            "HISTORY_BUSY" to HistoryProblem.Busy,
            "NEW_SERVER_ERROR" to HistoryProblem.Service,
        )
        for ((code, expected) in codes) {
            val header = if (expected == HistoryProblem.RateLimited) "60" else null
            val api = HistoricalDataApi { _, _ -> HttpResponse(503, """{"code":"$code","error":"internal"}""", header) }
            val failure = runCatching { api.assetHistory("session", assetId, AssetPeriod.DAY) }.exceptionOrNull() as HistoryException
            assertEquals(expected, failure.problem)
            assertEquals(header?.toLong(), failure.retryAfterSeconds)
            assertNull(failure.message)
        }
        val missing = HistoricalDataApi { _, _ -> HttpResponse(404, """{"error":"Active simulation not found"}""") }
        val failure = runCatching { missing.portfolioHistory("session", PortfolioPeriod.WEEK) }.exceptionOrNull() as HistoryException
        assertEquals(HistoryProblem.NoSimulation, failure.problem)
    }

    private fun snapshot(offset: Long, status: ValuationStatus = ValuationStatus.COMPLETE) =
        observation(ObservationType.HISTORICAL, HistoryTime.SnapshotDate(day.plusDays(offset)), status)

    private fun observation(
        type: ObservationType,
        time: HistoryTime,
        status: ValuationStatus = ValuationStatus.COMPLETE,
    ) = PortfolioObservation(type, time, balance.takeUnless { status == ValuationStatus.UNAVAILABLE }, status)
}

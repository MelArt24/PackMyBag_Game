package com.am24.packmybag.presentation.history

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.am24.packmybag.domain.HistoryProblem
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberBottom
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberStart
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.marker.rememberDefaultCartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.common.component.rememberShapeComponent
import com.patrykandpatrick.vico.compose.common.component.rememberTextComponent
import com.patrykandpatrick.vico.compose.common.fill
import com.patrykandpatrick.vico.core.cartesian.CartesianDrawingContext
import com.patrykandpatrick.vico.core.cartesian.CartesianMeasuringContext
import com.patrykandpatrick.vico.core.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.core.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.core.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.core.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.core.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.core.cartesian.data.lineSeries
import com.patrykandpatrick.vico.core.cartesian.layer.CartesianLayerDimensions
import com.patrykandpatrick.vico.core.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.core.cartesian.marker.DefaultCartesianMarker
import com.patrykandpatrick.vico.core.common.shape.CorneredShape
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.Duration
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

@Composable
internal fun <P> HistoricalLineChart(
    title: String,
    periods: List<P>,
    selected: P,
    periodLabel: (P) -> String,
    onSelect: (P) -> Unit,
    data: HistoryChartData?,
    loading: Boolean,
    problem: HistoryProblem?,
    retryAt: Instant?,
    onRefresh: () -> Unit,
    onPlotVisible: ((Boolean) -> Unit)? = null,
) {
    var waiting by remember(retryAt) { mutableStateOf(retryAt?.isAfter(Instant.now()) == true) }
    LaunchedEffect(retryAt) {
        if (retryAt != null && waiting) {
            delay(Duration.between(Instant.now(), retryAt).toMillis().coerceAtLeast(0).milliseconds)
            waiting = false
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            periods.forEach { period ->
                FilterChip(
                    selected = period == selected,
                    onClick = { onSelect(period) },
                    label = { Text(periodLabel(period)) },
                )
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (problem != null) {
            Text(
                if (data != null) "${problem.message} Showing previously loaded history." else problem.message,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (waiting) {
            Text("Refresh available after the server cooldown.", style = MaterialTheme.typography.bodySmall)
        }
        if (data != null) {
            Text(data.description, style = MaterialTheme.typography.bodySmall)
            data.valuationNotes.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            if (data.series.isEmpty()) {
                Text("No usable observations for this period.")
            } else {
                key(data) { HistoryPlot(data.series, onPlotVisible) }
            }
        }
        TextButton(onClick = onRefresh, enabled = !loading && !waiting) {
            Text(if (problem == null) "Refresh chart" else "Retry chart")
        }
    }
}

private class HistoryAxisItemPlacer(
    private val pointIndices: Set<Int>,
    private val aligned: HorizontalAxis.ItemPlacer = HorizontalAxis.ItemPlacer.aligned(
        spacing = { ((pointIndices.max() - pointIndices.min() + 1) / 2).coerceAtLeast(1) },
    ),
) : HorizontalAxis.ItemPlacer by aligned {
    private val pointValues = pointIndices.sorted().map { it.toDouble() }
    private val pointValueSet = pointValues.toSet()

    override fun getLabelValues(
        context: CartesianDrawingContext,
        visibleXRange: ClosedFloatingPointRange<Double>,
        fullXRange: ClosedFloatingPointRange<Double>,
        maxLabelWidth: Float,
    ): List<Double> =
        aligned.getLabelValues(context, visibleXRange, fullXRange, maxLabelWidth)
            .filter { it in pointValueSet }
            .ifEmpty { listOfNotNull(pointValues.firstOrNull { it in visibleXRange }) }

    override fun getWidthMeasurementLabelValues(
        context: CartesianMeasuringContext,
        layerDimensions: CartesianLayerDimensions,
        fullXRange: ClosedFloatingPointRange<Double>,
    ): List<Double> =
        measurementValues(aligned.getWidthMeasurementLabelValues(context, layerDimensions, fullXRange))

    override fun getHeightMeasurementLabelValues(
        context: CartesianMeasuringContext,
        layerDimensions: CartesianLayerDimensions,
        fullXRange: ClosedFloatingPointRange<Double>,
        maxLabelWidth: Float,
    ): List<Double> =
        measurementValues(
            aligned.getHeightMeasurementLabelValues(context, layerDimensions, fullXRange, maxLabelWidth),
        )

    private fun measurementValues(candidates: List<Double>): List<Double> =
        candidates.filter { it in pointValueSet }.ifEmpty { pointValues }
}

@Composable
private fun HistoryPlot(series: List<HistorySeries>, onPlotVisible: ((Boolean) -> Unit)?) {
    var modelReady by remember(series) { mutableStateOf(false) }
    val points = remember(series) { series.flatMap { it.points }.associateBy { it.x } }
    val model = remember { CartesianChartModelProducer() }
    val bottom = remember(points) {
        CartesianValueFormatter { _, x, _ -> points[x.roundToInt()]?.axisLabel ?: "—" }
    }
    val usd = remember { NumberFormat.getCurrencyInstance(Locale.US) }
    val axisUsd = remember(usd) { CartesianValueFormatter { _, y, _ -> usd.format(y) } }
    val tooltip = remember(points) {
        DefaultCartesianMarker.ValueFormatter { _, targets ->
            points[targets.first().x.roundToInt()]?.let { point ->
                "${point.markerLabel}\n${point.value.usdLabel()}"
            }.orEmpty()
        }
    }
    val colors = MaterialTheme.colorScheme
    val axisLabel = rememberTextComponent(color = colors.onSurfaceVariant, textSize = 10.sp)
    val marker = rememberDefaultCartesianMarker(
        label = rememberTextComponent(
            color = colors.onSurface,
            background = rememberShapeComponent(fill(colors.surfaceContainerHighest)),
            lineCount = 2,
        ),
        valueFormatter = tooltip,
    )
    val lines = series.map { segment ->
        val color = when (segment.style) {
            HistorySeriesStyle.Regular -> colors.primary
            HistorySeriesStyle.Initial -> colors.secondary
            HistorySeriesStyle.Live -> colors.tertiary
            HistorySeriesStyle.Stale, HistorySeriesStyle.StaleLive -> Color(0xFFDA9A2A)
        }
        val fill = fill(color)
        val dot = rememberShapeComponent(fill, CorneredShape.Pill)
        remember(color, dot, segment.points.size) {
            LineCartesianLayer.Line(
                fill = LineCartesianLayer.LineFill.single(fill),
                pointProvider = if (segment.points.size == 1) {
                    LineCartesianLayer.PointProvider.single(LineCartesianLayer.Point(dot, sizeDp = 8f))
                } else null,
            )
        }
    }
    val ranges = remember(points) {
        val low = points.values.minOf { it.value }.toDouble()
        val high = points.values.maxOf { it.value }.toDouble()
        val margin = maxOf((high - low) * 0.08, kotlin.math.abs(low) * 0.000001, 0.01)
        val singleX = points.keys.singleOrNull()?.toDouble()
        CartesianLayerRangeProvider.fixed(
            minX = singleX?.minus(1),
            maxX = singleX?.plus(1),
            minY = low - margin,
            maxY = high + margin,
        )
    }
    LaunchedEffect(model, series) {
        model.runTransaction {
            lineSeries {
                series.forEach { segment ->
                    series(segment.points.map { it.x }, segment.points.map { it.value.toDouble() })
                }
            }
        }
        modelReady = true
    }
    val itemPlacer = remember(points) { HistoryAxisItemPlacer(points.keys) }
    CartesianChartHost(
        chart = rememberCartesianChart(
            rememberLineCartesianLayer(LineCartesianLayer.LineProvider.series(lines), rangeProvider = ranges),
            startAxis = VerticalAxis.rememberStart(label = axisLabel, valueFormatter = axisUsd),
            bottomAxis = HorizontalAxis.rememberBottom(
                label = axisLabel,
                valueFormatter = bottom,
                itemPlacer = itemPlacer,
            ),
            marker = marker,
            getXStep = { 1.0 },
        ),
        modelProducer = model,
        modifier = Modifier.fillMaxWidth().height(210.dp).then(
            if (modelReady && onPlotVisible != null) {
                Modifier.onGloballyPositioned { coordinates ->
                    val bounds = coordinates.boundsInWindow()
                    onPlotVisible(bounds.width > 0 && bounds.height > 0)
                }
            } else Modifier
        ),
        scrollState = rememberVicoScrollState(scrollEnabled = false),
        animationSpec = null,
        animateIn = false,
    )
}

private fun BigDecimal.usdLabel(): String =
    NumberFormat.getCurrencyInstance(Locale.US).apply { maximumFractionDigits = 10 }.format(this)

private val HistoryProblem.message: String
    get() = when (this) {
        HistoryProblem.InvalidAsset -> "The asset identifier is invalid."
        HistoryProblem.InvalidPeriod -> "This history period is unavailable."
        HistoryProblem.AssetNotFound -> "This asset is no longer available."
        HistoryProblem.UnsupportedAsset -> "Price history is unavailable for this asset."
        HistoryProblem.ProviderUnavailable -> "The price history provider is unavailable."
        HistoryProblem.RateLimited -> "The history provider is rate limiting requests."
        HistoryProblem.Timeout -> "The history request timed out."
        HistoryProblem.Busy -> "The history service is busy."
        HistoryProblem.NoSimulation -> "There is no active simulation."
        HistoryProblem.SimulationChanged -> "The active simulation has changed."
        HistoryProblem.SessionExpired -> "Sign in again to view history."
        HistoryProblem.Connection -> "Could not connect to the history service."
        HistoryProblem.Service -> "History is temporarily unavailable."
    }

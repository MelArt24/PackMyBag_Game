package com.am24.packmybag.presentation.history

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import java.text.NumberFormat
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import com.am24.packmybag.R
import com.am24.packmybag.data.game.PricePoint
import java.util.Currency
import kotlin.math.roundToInt

@Composable
internal fun HistoricalLineChart(
    history: List<PricePoint>,
    selected: HistoryPeriod,
    title: Int = R.string.market_history,
    emptyMessage: Int = R.string.market_empty_history,
    onSelect: (HistoryPeriod) -> Unit,
) {
    val points = remember(history, selected) { history.forPeriod(selected) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HistoryPeriod.entries.forEach { period ->
                FilterChip(
                    selected = period == selected,
                    onClick = { onSelect(period) },
                    label = {
                        Text(period.days?.let { stringResource(R.string.market_history_days, it) }
                            ?: stringResource(R.string.market_history_all))
                    },
                )
            }
        }
        if (points.isEmpty()) Text(stringResource(emptyMessage))
        else key(points) { HistoryPlot(points) }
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
private fun HistoryPlot(history: List<PricePoint>) {
    val points = remember(history) { history.associateBy { it.day } }
    val model = remember(history) { CartesianChartModelProducer() }
    val dayFormat = stringResource(R.string.game_event_day)
    val locale = LocalConfiguration.current.locales[0]
    val bottom = remember(points, dayFormat, locale) {
        CartesianValueFormatter { _, x, _ ->
            points[x.roundToInt()]?.let { String.format(locale, dayFormat, it.day) }.orEmpty()
        }
    }
    val usd = remember(locale) {
        NumberFormat.getCurrencyInstance(locale).apply { currency = Currency.getInstance("USD") }
    }
    val axisUsd = remember(usd) { CartesianValueFormatter { _, y, _ -> usd.format(y) } }
    val tooltip = remember(points, usd, dayFormat, locale) {
        DefaultCartesianMarker.ValueFormatter { _, targets ->
            points[targets.first().x.roundToInt()]?.let { point ->
                String.format(locale, dayFormat, point.day) + "\n" + usd.format(point.priceUsd)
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
    val lineFill = fill(colors.primary)
    val dot = rememberShapeComponent(lineFill, CorneredShape.Pill)
    val line = remember(lineFill, dot, history.size) {
        LineCartesianLayer.Line(
            fill = LineCartesianLayer.LineFill.single(lineFill),
            pointProvider = if (history.size == 1) {
                LineCartesianLayer.PointProvider.single(LineCartesianLayer.Point(dot, sizeDp = 8f))
            } else null,
        )
    }
    val ranges = remember(points) {
        val low = history.minOf { it.priceUsd }.toDouble()
        val high = history.maxOf { it.priceUsd }.toDouble()
        val margin = maxOf((high - low) * 0.08, low * 0.000001, 0.01)
        val singleDay = points.keys.singleOrNull()?.toDouble()
        CartesianLayerRangeProvider.fixed(
            minX = singleDay?.minus(1),
            maxX = singleDay?.plus(1),
            minY = (low - margin).coerceAtLeast(0.0),
            maxY = high + margin,
        )
    }
    LaunchedEffect(model) {
        model.runTransaction {
            lineSeries { series(history.map { it.day }, history.map { it.priceUsd.toDouble() }) }
        }
    }
    val itemPlacer = remember(points) { HistoryAxisItemPlacer(points.keys) }
    CartesianChartHost(
        chart = rememberCartesianChart(
            rememberLineCartesianLayer(LineCartesianLayer.LineProvider.series(listOf(line)), rangeProvider = ranges),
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
        modifier = Modifier.fillMaxWidth().height(210.dp),
        scrollState = rememberVicoScrollState(scrollEnabled = false),
        animationSpec = null,
        animateIn = false,
    )
}

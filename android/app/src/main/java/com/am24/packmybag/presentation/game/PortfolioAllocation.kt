package com.am24.packmybag.presentation.game

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.am24.packmybag.R
import com.am24.packmybag.data.game.Portfolio
import com.am24.packmybag.presentation.elements.GameValue
import com.am24.packmybag.ui.theme.buttonGreen
import java.math.BigDecimal
import java.math.MathContext

private data class AllocationSlice(val label: Int, val color: Color, val share: BigDecimal)

@Composable
internal fun PortfolioAllocation(portfolio: Portfolio) {
    if (portfolio.equityUsd.signum() <= 0) {
        GameValue(R.string.game_equity, usd(portfolio.equityUsd))
        return
    }
    fun slice(label: Int, color: Color, amount: BigDecimal) =
        AllocationSlice(label, color, amount.divide(portfolio.equityUsd, MathContext.DECIMAL64))

    val slices = listOf(
        slice(R.string.game_cash, buttonGreen, portfolio.cashBalanceUsd),
        slice(R.string.game_stocks_value, Color(0xFF64CBE0), portfolio.holdingsValueUsd),
        slice(R.string.game_locked_capital, Color(0xFFB39DFF), portfolio.lockedCapitalUsd),
    )
    AllocationChart(slices, usd(portfolio.equityUsd))
    slices.forEach { slice ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(slice.color, CircleShape))
            Text(stringResource(slice.label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(percent(slice.share.movePointRight(2)), style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun AllocationChart(slices: List<AllocationSlice>, totalLabel: String) {
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        reveal.animateTo(1f, tween(durationMillis = 1100, easing = FastOutSlowInEasing))
    }
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.widthIn(max = 232.dp).fillMaxWidth().aspectRatio(1f)) {
            val stroke = Stroke(22.dp.toPx())
            val diameter = size.minDimension - stroke.width
            val origin = Offset((size.width - diameter) / 2, (size.height - diameter) / 2)
            var startAngle = -90f
            val revealedAngle = 360f * reveal.value
            slices.forEach { slice ->
                val sweep = (slice.share.toFloat()).coerceIn(0f, 1f) * 360f
                val visibleSweep = (revealedAngle - (startAngle + 90f) - 1.5f)
                    .coerceIn(0f, (sweep - 3f).coerceAtLeast(0f))
                if (visibleSweep > 0f) {
                    drawArc(
                        color = slice.color,
                        startAngle = startAngle + 1.5f,
                        sweepAngle = visibleSweep,
                        useCenter = false,
                        topLeft = origin,
                        size = Size(diameter, diameter),
                        style = stroke,
                    )
                }
                startAngle += sweep
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(R.string.game_equity),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(totalLabel, Modifier.padding(horizontal = 32.dp), textAlign = TextAlign.Center, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

package com.am24.packmybag.presentation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.am24.packmybag.R
import com.am24.packmybag.domain.Holding
import com.am24.packmybag.domain.Portfolio
import com.am24.packmybag.domain.PortfolioProblem
import com.am24.packmybag.domain.ValuationStatus
import com.am24.packmybag.ui.theme.CodaFontFamily
import java.math.BigDecimal
import java.math.MathContext
import java.text.NumberFormat
import java.util.Locale

private val cashColor = Color(0xFF87CFA5)
private val assetColors = listOf(
    Color(0xFF64CBE0), Color(0xFFB39DFF), Color(0xFFF5CB80), Color(0xFFE59A9F),
    Color(0xFF82A5FF), Color(0xFFF0A77F),
)

private data class AllocationSlice(val label: String, val color: Color, val share: BigDecimal?)

@Composable
internal fun PortfolioScreen(
    state: PortfolioUiState,
    onRefresh: () -> Unit,
    onHistory: () -> Unit,
    onNavigateToAsset: (String) -> Unit,
    performanceHistory: @Composable () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(stringResource(R.string.portfolio_title), fontFamily = CodaFontFamily, fontSize = 30.sp)
            Row {
                TextButton(onClick = onHistory) { Text(stringResource(R.string.history_title)) }
                TextButton(onClick = onRefresh, enabled = !state.loading) {
                    Text(stringResource(R.string.portfolio_refresh))
                }
            }
            PortfolioFeedback(state)
        }
        item { performanceHistory() }
        val portfolio = state.portfolio
        if (portfolio != null) {
            item { PortfolioAllocation(portfolio) }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Text(
                        portfolioPnl(R.string.portfolio_pnl, portfolio.totalPnlUsd, portfolio.totalPnlPct),
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text(stringResource(R.string.portfolio_holdings), fontFamily = CodaFontFamily, fontSize = 22.sp)
                    Text(
                        stringResource(R.string.portfolio_assets_count, portfolio.holdings.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (portfolio.holdings.isEmpty()) Text(stringResource(R.string.portfolio_empty))
            }
            val holdings = portfolio.holdings.sortedByDescending { it.marketValueUsd }
            items(holdings, key = { it.assetId }) { holding ->
                HoldingRow(holding, portfolio.totalValueUsd) { onNavigateToAsset(holding.assetId) }
            }
        }
    }
}

@Composable
private fun PortfolioAllocation(portfolio: Portfolio) {
    val cashLabel = stringResource(R.string.portfolio_us_dollars)
    val slices = buildList {
        portfolio.holdings.forEachIndexed { index, holding ->
            add(AllocationSlice(
                holding.ticker,
                assetColors[index % assetColors.size],
                portfolioShare(holding.marketValueUsd, portfolio.totalValueUsd),
            ))
        }
        add(AllocationSlice(cashLabel, cashColor, portfolioShare(portfolio.cashBalanceUsd, portfolio.totalValueUsd)))
    }.sortedByDescending { it.share }
    val money = remember { NumberFormat.getCurrencyInstance(Locale.US) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val totalLabel = portfolio.totalValueUsd?.let(money::format) ?: stringResource(R.string.portfolio_placeholder)
        AllocationChart(slices, totalLabel)
        slices.forEach { slice ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(8.dp).background(slice.color, CircleShape))
                Text(
                    slice.label,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    formatPortfolioShare(slice.share),
                    style = MaterialTheme.typography.titleSmall,
                )
            }
        }
        Text(
            stringResource(R.string.trade_cash_balance, portfolioMoney(portfolio.cashBalanceUsd)),
            color = cashColor,
        )
    }
}

@Composable
private fun AllocationChart(slices: List<AllocationSlice>, totalLabel: String) {
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        reveal.animateTo(1f, tween(durationMillis = 1100, easing = FastOutSlowInEasing))
    }
    Box(Modifier.fillMaxWidth().height(248.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(232.dp)) {
            val stroke = Stroke(22.dp.toPx())
            val diameter = size.minDimension - stroke.width
            val origin = Offset((size.width - diameter) / 2, (size.height - diameter) / 2)
            var startAngle = -90f
            val revealedAngle = 360f * reveal.value
            slices.forEach { slice ->
                val sweep = (slice.share?.toFloat() ?: 0f).coerceIn(0f, 1f) * 360f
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
                stringResource(R.string.portfolio_total),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(totalLabel, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            Text("USD", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun PortfolioFeedback(state: PortfolioUiState) {
    if (state.loading) {
        Text(stringResource(if (state.portfolio == null) R.string.portfolio_loading else R.string.portfolio_refreshing))
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    if (state.missing) Text(stringResource(R.string.portfolio_missing))
    state.problem?.let {
        PortfolioWarning(if (state.portfolio != null) R.string.portfolio_outdated else it.message)
    }
    when (state.portfolio?.valuationStatus) {
        ValuationStatus.STALE_QUOTES -> PortfolioWarning(R.string.portfolio_stale)
        ValuationStatus.UNAVAILABLE -> PortfolioWarning(R.string.portfolio_unavailable)
        else -> Unit
    }
}

private fun portfolioShare(value: BigDecimal?, total: BigDecimal?): BigDecimal? =
    total?.takeIf { it.signum() > 0 }?.let { value?.divide(it, MathContext.DECIMAL64) }

@Composable
private fun formatPortfolioShare(share: BigDecimal?): String {
    val percent = remember { NumberFormat.getPercentInstance(Locale.US).apply { maximumFractionDigits = 1 } }
    return share?.let(percent::format) ?: stringResource(R.string.portfolio_placeholder)
}

@Composable
internal fun HoldingRow(
    holding: Holding,
    portfolioTotalUsd: BigDecimal?,
    onClick: () -> Unit,
) {
    val share = portfolioShare(holding.marketValueUsd, portfolioTotalUsd)
    val money = remember { NumberFormat.getCurrencyInstance(Locale.US) }
    Row(
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF1B1F26))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                holding.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    holding.ticker,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            holding.marketValueUsd?.let(money::format) ?: stringResource(R.string.portfolio_placeholder),
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
        )
        Text(
            formatPortfolioShare(share),
            modifier = Modifier.widthIn(min = 38.dp),
            textAlign = TextAlign.End,
            color = assetColors.first(),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
        )
    }
}

@Composable
internal fun PortfolioWarning(label: Int) {
    Text(stringResource(label), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

internal val PortfolioProblem.message: Int
    get() = when (this) {
        PortfolioProblem.Connection -> R.string.portfolio_connection
        PortfolioProblem.SessionExpired -> R.string.portfolio_session_expired
        PortfolioProblem.Service -> R.string.portfolio_service
        PortfolioProblem.SimulationChanged -> R.string.portfolio_simulation_changed
    }

@Composable
internal fun portfolioMoney(value: BigDecimal?): String =
    value?.let(::formatUsd) ?: stringResource(R.string.portfolio_placeholder)

@Composable
internal fun portfolioPnl(label: Int, amount: BigDecimal?, percent: BigDecimal?): String =
    stringResource(label, portfolioMoney(amount), percent?.let { "${it.toPlainString()}%" }
        ?: stringResource(R.string.portfolio_placeholder))

internal fun BigDecimal.displayDecimal(): String = stripTrailingZeros().toPlainString()

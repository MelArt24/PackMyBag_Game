package com.am24.packmybag.presentation.game

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.am24.packmybag.ui.theme.darkBlue
import com.am24.packmybag.ui.theme.lightBlue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.am24.packmybag.R
import com.am24.packmybag.presentation.elements.GameAction
import com.am24.packmybag.presentation.elements.GameIcon
import com.am24.packmybag.presentation.elements.GameSection
import com.am24.packmybag.presentation.elements.GameTitle
import com.am24.packmybag.presentation.elements.GameValue
import com.am24.packmybag.presentation.elements.gameDivider
import com.am24.packmybag.presentation.elements.gameShape
import com.am24.packmybag.presentation.elements.gameSurface
import com.am24.packmybag.data.game.DailyReport
import com.am24.packmybag.data.game.EventReport
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Currency

// The API exposes these settings only after creating or restoring a run.
private val startingCapital = BigDecimal("10000.00")
private val victoryTarget = BigDecimal("20000.00")
private val defeatThreshold = BigDecimal("100.00")
private const val gameDays = 60

@Composable
internal fun StartGameScreen(enabled: Boolean, onStart: () -> Unit, onProfile: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewportHeight = maxHeight
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .heightIn(min = viewportHeight).padding(24.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(darkBlue, gameSurface)), gameShape)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GameIcon(R.drawable.ic_stocks, lightBlue, Modifier.size(48.dp))
                GameTitle(stringResource(R.string.game_start_title))
                GameValue(R.string.game_victory_target, usd(victoryTarget))
            }
            Column(Modifier.padding(vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                GameMetric(R.string.game_starting_capital, usd(startingCapital))
                GameMetric(R.string.game_duration, stringResource(R.string.game_days, gameDays))
                HorizontalDivider(color = gameDivider)
                Text(stringResource(R.string.game_start_rules))
                Text(
                    stringResource(R.string.game_end_rules, usd(victoryTarget), gameDays, usd(defeatThreshold)),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                GameAction(R.string.start_game, onStart, enabled)
                TextButton(onClick = onProfile) { Text(stringResource(R.string.game_profile), color = lightBlue) }
            }
        }
    }
}

@Composable
internal fun HomeScreen(
    state: GameUiState,
    onNextDay: () -> Unit,
    onPortfolio: () -> Unit,
    onAsset: (String) -> Unit,
    onVentures: () -> Unit,
) {
    val game = state.game ?: return
    GamePage {
        GameTitle(stringResource(R.string.game_day, game.currentDay, game.maxDays))
        GameMetric(R.string.game_difficulty, gameLabel(game.difficulty))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val portfolio = state.portfolio
            if (portfolio != null) {
                GameValue(R.string.game_equity, usd(portfolio.equityUsd))
                GameMetric(R.string.game_total_return, percent(portfolio.totalPnlPct))
                GameMetric(R.string.game_cash, usd(portfolio.cashBalanceUsd))
                GameMetric(R.string.game_stocks_value, usd(portfolio.holdingsValueUsd))
                GameMetric(R.string.game_locked_capital, usd(portfolio.lockedCapitalUsd))
                if (game.targetEquityUsd.signum() > 0) {
                    Text(stringResource(R.string.game_victory_progress, usd(portfolio.equityUsd), usd(game.targetEquityUsd)))
                    val fraction = portfolio.equityUsd.divide(game.targetEquityUsd, 6, RoundingMode.HALF_UP)
                    LinearProgressIndicator(
                        progress = { fraction.toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else if (!state.busy) {
                Text(stringResource(R.string.game_portfolio_unavailable))
            } else {
                Text(stringResource(R.string.game_loading_portfolio))
            }
        }
        GameAction(R.string.game_next_day, onNextDay, state.canMutate)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            GameSection(stringResource(R.string.portfolio_holdings), Modifier.weight(1f))
            TextButton(onClick = onPortfolio) { Text(stringResource(R.string.game_portfolio), color = lightBlue) }
        }
        state.portfolio?.let { portfolio ->
            if (portfolio.holdings.isEmpty()) Text(stringResource(R.string.portfolio_no_holdings))
            portfolio.holdings.take(3).forEach { holding ->
                HoldingRow(holding) { onAsset(holding.assetId) }
            }
        }
        HorizontalDivider(color = gameDivider)
        GameMetric(R.string.game_market_trend, gameLabel(game.marketTrend))
        GameSection(stringResource(R.string.game_latest_news))
        val news = state.latestNews
        val event = news?.event
        if (event != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                GameIcon(R.drawable.ic_stocks, lightBlue, Modifier.size(56.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.game_event_day, news.completedDay), color = lightBlue)
                    EventDetails(event)
                }
            }
        } else {
            Text(stringResource(R.string.game_no_news))
        }
        OutlinedButton(
            onClick = onVentures,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = gameShape,
        ) { Text(stringResource(R.string.game_ventures), color = lightBlue) }
    }
}

@Composable
internal fun DailyReportDialog(report: DailyReport, finished: Boolean, onContinue: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        containerColor = gameSurface,
        shape = gameShape,
        title = { GameSection(stringResource(R.string.game_daily_report, report.completedDay)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                report.equityUsd?.let { GameMetric(R.string.game_closing_equity, usd(it)) }
                report.equityChangeUsd?.let {
                    GameMetric(R.string.game_equity_change, if (it.signum() > 0) "+${usd(it)}" else usd(it))
                }
                GameMetric(R.string.game_market_trend, gameLabel(report.marketTrend))
                report.event?.let {
                    Text(stringResource(R.string.game_market_event), style = MaterialTheme.typography.titleMedium)
                    EventDetails(it)
                }
                if (report.startupOutcomes.isNotEmpty()) {
                    Text(stringResource(R.string.game_startup_outcomes), style = MaterialTheme.typography.titleMedium)
                    report.startupOutcomes.forEach {
                        Text(stringResource(R.string.game_startup_outcome, it.investment.name, gameLabel(it.outcome)))
                        GameMetric(R.string.game_payout, usd(it.payoutUsd))
                    }
                }
                val difficulty = report.currentDifficulty
                if (report.difficultyChanged == true && difficulty != null) {
                    Text(stringResource(
                        R.string.game_difficulty_transition, gameLabel(report.completedDifficulty), gameLabel(difficulty),
                    ))
                }
                val achievements = report.progression?.newlyUnlockedAchievements.orEmpty()
                if (achievements.isNotEmpty()) {
                    Text(stringResource(R.string.game_achievements_unlocked), style = MaterialTheme.typography.titleMedium)
                    achievements.forEach {
                        Text(
                            text = it.name,
                            color = Color.White
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onContinue) {
                Text(stringResource(if (finished) R.string.game_view_result else R.string.game_continue), color = lightBlue)
            }
        },
    )
}

@Composable
private fun EventDetails(event: EventReport) {
    Text(gameLabel(event.eventType))
    event.targetTicker?.let { GameMetric(R.string.game_event_company, it) }
    event.targetSector?.let { GameMetric(R.string.game_event_sector, gameLabel(it)) }
    event.effectRate?.let { GameMetric(R.string.game_event_effect, percent(it.movePointRight(2))) }
    event.cashLossUsd?.let { GameMetric(R.string.game_event_cash_loss, usd(it)) }
}

@Composable
internal fun GamePanel(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = gameShape, colors = CardDefaults.cardColors(containerColor = gameSurface)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
internal fun GameMetric(label: Int, value: String) {
    Text(stringResource(R.string.game_metric, stringResource(label), value))
}

private fun gameLabel(value: String) =
    value.replace('_', ' ').lowercase().replaceFirstChar { it.titlecase() }

@Composable
internal fun usd(value: BigDecimal, maxFractionDigits: Int = 2): String =
    NumberFormat.getCurrencyInstance(LocalConfiguration.current.locales[0]).apply {
        currency = Currency.getInstance("USD")
        minimumFractionDigits = 2
        maximumFractionDigits = maxFractionDigits
    }.format(value)

@Composable
internal fun percent(percentagePoints: BigDecimal): String =
    NumberFormat.getPercentInstance(LocalConfiguration.current.locales[0]).apply {
        maximumFractionDigits = 2
    }.format(percentagePoints.movePointLeft(2))

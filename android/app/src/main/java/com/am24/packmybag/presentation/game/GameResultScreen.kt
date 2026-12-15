package com.am24.packmybag.presentation.game

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.am24.packmybag.R
import com.am24.packmybag.data.game.GameResult
import com.am24.packmybag.presentation.elements.GameAction
import com.am24.packmybag.presentation.elements.GameIcon
import com.am24.packmybag.presentation.elements.GameTitle
import com.am24.packmybag.presentation.elements.GameValue
import com.am24.packmybag.presentation.elements.gameDivider
import com.am24.packmybag.presentation.elements.gameShape
import com.am24.packmybag.presentation.elements.gameSurface
import com.am24.packmybag.ui.theme.CodaFontFamily
import com.am24.packmybag.ui.theme.buttonGreen
import com.am24.packmybag.ui.theme.buttonRed
import com.am24.packmybag.ui.theme.lightBlue
import java.math.MathContext

internal fun GameResult.outcomeLabel(maxDays: Int): Int = when {
    status == "WON" -> R.string.game_result_victory
    completedDays < maxDays -> R.string.game_result_early_defeat
    else -> R.string.game_result_defeat
}

@Composable
internal fun GameResultScreen(
    result: GameResult,
    maxDays: Int,
    canPlayAgain: Boolean,
    onPlayAgain: () -> Unit,
    onPortfolio: () -> Unit,
    onMarket: () -> Unit,
    onVentures: () -> Unit,
    onProfile: () -> Unit,
) {
    GamePage {
        ResultSummary(result, maxDays)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            val accent = changeColor(result.totalPnlUsd)
            ResultStat(R.string.game_result_total_pnl, signedUsd(result.totalPnlUsd), Modifier.weight(1f), accent)
            ResultStat(
                R.string.game_total_return, percent(result.returnPercent), Modifier.weight(1f),
                changeColor(result.returnPercent),
            )
        }

        HorizontalDivider(color = gameDivider)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ResultStat(
                R.string.game_result_completed_days,
                stringResource(R.string.game_result_days, result.completedDays, maxDays),
                Modifier.weight(1f),
            )
            ResultStat(
                R.string.game_result_trade_count,
                stringResource(R.string.game_result_count, result.tradeCount),
                Modifier.weight(1f),
            )
            ResultStat(
                R.string.game_result_completion_xp,
                stringResource(R.string.game_result_xp, result.completionXp),
                Modifier.weight(1f),
                lightBlue,
            )
        }

        GameAction(R.string.game_play_again, onPlayAgain, canPlayAgain)
        OutlinedButton(
            onClick = onPortfolio,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = gameShape,
        ) { Text(stringResource(R.string.game_result_view_portfolio), color = lightBlue) }
        OutlinedButton(
            onClick = onVentures,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = gameShape,
        ) { Text(stringResource(R.string.game_ventures), color = lightBlue) }
    }
}

@Composable
private fun ResultSummary(result: GameResult, maxDays: Int) {
    val won = result.status == "WON"
    val accent = if (won) buttonGreen else buttonRed
    val icon = if (won) R.drawable.ic_achievement_award else R.drawable.ic_stocks
    val tint = if (won) Color(0xFF174B30) else Color(0xFF512A32)
    Column(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(tint, gameSurface)), gameShape)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GameIcon(icon, accent, Modifier.size(52.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    stringResource(R.string.game_result_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                )
                GameTitle(stringResource(result.outcomeLabel(maxDays)))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            GameValue(R.string.game_result_final_equity, usd(result.finalEquityUsd))
        }
        if (result.targetEquityUsd.signum() > 0) {
            val progress = result.finalEquityUsd.divide(result.targetEquityUsd, MathContext.DECIMAL64)
            LinearProgressIndicator(
                progress = { progress.toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = accent,
                trackColor = accent.copy(alpha = 0.18f),
                drawStopIndicator = {},
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ResultStat(R.string.game_starting_capital, usd(result.initialCapitalUsd), Modifier.weight(1f))
            ResultStat(R.string.game_victory_target, usd(result.targetEquityUsd), Modifier.weight(1f), accent)
        }
    }
}

@Composable
private fun ResultStat(
    label: Int,
    value: String,
    modifier: Modifier,
    accent: Color = MaterialTheme.colorScheme.onSurface,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, style = MaterialTheme.typography.titleMedium, fontFamily = CodaFontFamily, color = accent)
    }
}

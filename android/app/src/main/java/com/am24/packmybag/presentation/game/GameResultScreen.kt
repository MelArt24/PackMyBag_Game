package com.am24.packmybag.presentation.game

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.am24.packmybag.R
import com.am24.packmybag.data.game.GameResult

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
        Text(stringResource(R.string.game_result_title), style = MaterialTheme.typography.headlineMedium)
        Text(
            stringResource(result.outcomeLabel(maxDays)),
            style = MaterialTheme.typography.titleLarge,
            color = if (result.status == "WON") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        )
        GamePanel {
            GameMetric(R.string.game_result_final_equity, usd(result.finalEquityUsd))
            GameMetric(R.string.game_starting_capital, usd(result.initialCapitalUsd))
            GameMetric(R.string.game_victory_target, usd(result.targetEquityUsd))
            GameMetric(R.string.game_result_total_pnl, signedUsd(result.totalPnlUsd))
            GameMetric(R.string.game_total_return, percent(result.returnPercent))
            GameMetric(R.string.game_result_completed_days, stringResource(R.string.game_result_days, result.completedDays, maxDays))
            GameMetric(R.string.game_result_trade_count, stringResource(R.string.game_result_count, result.tradeCount))
            GameMetric(R.string.game_result_completion_xp, stringResource(R.string.game_result_xp, result.completionXp))
        }
        Button(onPlayAgain, Modifier.fillMaxWidth(), enabled = canPlayAgain) {
            Text(stringResource(R.string.game_play_again))
        }
        TextButton(onClick = onPortfolio) { Text(stringResource(R.string.game_result_view_portfolio)) }
        TextButton(onClick = onMarket) { Text(stringResource(R.string.game_market)) }
        TextButton(onClick = onVentures) { Text(stringResource(R.string.game_ventures)) }
        TextButton(onClick = onProfile) { Text(stringResource(R.string.game_profile)) }
    }
}

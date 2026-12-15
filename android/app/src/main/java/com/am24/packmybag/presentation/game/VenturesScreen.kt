package com.am24.packmybag.presentation.game

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.am24.packmybag.R
import com.am24.packmybag.presentation.elements.GameAction
import com.am24.packmybag.presentation.elements.GameSection
import com.am24.packmybag.presentation.elements.gameShape
import com.am24.packmybag.presentation.elements.gameSurface
import com.am24.packmybag.data.game.*
import java.math.BigDecimal
import java.text.DecimalFormatSymbols

@Composable
internal fun VenturesScreen(model: VenturesViewModel, state: GameUiState) {
    RunReadPage(model, state.revision, R.string.game_ventures) { overview ->
        val activeGame = state.game?.status == "ACTIVE" && state.result == null
        GameMetric(R.string.game_locked_capital, usd(overview.active.fold(BigDecimal.ZERO) { sum, it -> sum + it.amountUsd }))
        GameMetric(R.string.game_cash, usd(overview.cashBalanceUsd))

        if (activeGame) {
            val offer = overview.offer
            val terms = overview.categories.firstOrNull { it.category == offer?.category }
            if (offer != null && terms != null) {
                val current = state.game.currentDay == overview.currentDay &&
                    state.game.cashBalanceUsd.compareTo(overview.cashBalanceUsd) == 0
                if (state.synchronized && !current) Text(stringResource(R.string.game_stale_state))
                OfferPanel(
                    offer, terms, overview, state.canMutate && current, state.revision,
                ) { input -> model.invest(state.revision, overview.currentDay, offer.offerId, input) }
            } else Text(stringResource(R.string.venture_unavailable))

            overview.categories.filter { it.firstDay > overview.currentDay }.sortedBy { it.firstDay }.forEach {
                Text(stringResource(R.string.venture_locked_stage, ventureLabel(it.category), it.firstDay))
            }
        }

        GameSection(stringResource(R.string.venture_active))
        if (overview.active.isEmpty()) Text(stringResource(R.string.venture_no_active))
        overview.active.forEach { investment ->
            GamePanel {
                InvestmentHeader(investment)
                val duration = investment.maturityDay - investment.investedDay + 1
                val elapsed = (overview.currentDay - investment.investedDay).coerceIn(0, duration)
                if (activeGame) {
                    LinearProgressIndicator(progress = { elapsed.toFloat() / duration }, modifier = Modifier.fillMaxWidth())
                    Text(stringResource(R.string.venture_progress, elapsed, duration))
                } else Text(stringResource(R.string.venture_unsettled))
            }
        }

        GameSection(stringResource(R.string.venture_history))
        if (overview.completed.isEmpty()) Text(stringResource(R.string.venture_no_history))
        overview.completed.sortedByDescending { it.investment.maturityDay }.forEach { result ->
            GamePanel {
                InvestmentHeader(result.investment)
                GameMetric(R.string.venture_outcome, ventureLabel(result.outcome))
                GameMetric(R.string.game_payout, usd(result.payoutUsd))
                GameMetric(R.string.venture_pnl, usd(result.payoutUsd - result.investment.amountUsd))
            }
        }
    }
}

@Composable
private fun OfferPanel(
    offer: VentureOffer,
    terms: VentureTerms,
    overview: Ventures,
    enabled: Boolean,
    revision: Int,
    onInvest: (BigDecimal) -> Boolean,
) {
    val restriction = overview.investmentRestriction(offer)
    var showDialog by rememberSaveable(offer.offerId, revision) { mutableStateOf(false) }
    GamePanel {
        Text(offer.name, style = MaterialTheme.typography.titleMedium)
        GameMetric(R.string.venture_category, ventureLabel(offer.category))
        GameMetric(R.string.game_duration, stringResource(R.string.game_days, terms.durationDays))
        GameMetric(R.string.venture_expiry, stringResource(R.string.game_event_day, offer.availableUntilDay))
        if (offer.lastInvestmentDay < offer.availableUntilDay) {
            GameMetric(R.string.venture_last_entry, stringResource(R.string.game_event_day, offer.lastInvestmentDay))
        }
        terms.outcomes().forEach { (label, odds) ->
            Text(stringResource(
                R.string.venture_odds, stringResource(label), percent(odds.probability.movePointRight(2)),
                odds.payoutMultiplier.stripTrailingZeros().toPlainString(),
            ))
        }
        restriction?.let { Text(stringResource(it)) }
        GameAction(R.string.venture_invest, { showDialog = true }, enabled && restriction == null)
    }
    if (showDialog && restriction == null) {
        StartupInvestmentDialog(offer, terms, overview.cashBalanceUsd, enabled, { showDialog = false }) { input ->
            if (onInvest(input)) showDialog = false
        }
    }
}

@Composable
private fun StartupInvestmentDialog(
    offer: VentureOffer,
    terms: VentureTerms,
    cash: BigDecimal,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onInvest: (BigDecimal) -> Unit,
) {
    var input by rememberSaveable { mutableStateOf("") }
    val separator = DecimalFormatSymbols.getInstance(LocalConfiguration.current.locales[0]).decimalSeparator
    val amount = investmentAmount(input, cash, separator)
    val invalid = input.isNotBlank() && amount == null
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = gameSurface,
        shape = gameShape,
        title = { GameSection(stringResource(R.string.venture_invest_in, offer.name)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.venture_lock_notice))
                GameMetric(R.string.game_cash, usd(cash))
                OutlinedTextField(
                    value = input,
                    modifier = Modifier.fillMaxWidth(),
                    shape = gameShape,
                    onValueChange = { if (it.length <= 16) input = it },
                    label = { Text(stringResource(R.string.venture_amount)) },
                    supportingText = {
                        Text(stringResource(R.string.venture_range, usd(minimumInvestment), usd(investmentMaximum(cash))))
                    },
                    singleLine = true,
                    isError = invalid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                terms.outcomes().forEach { (label, odds) ->
                    val payout = amount?.let(odds::payout)
                    val dash = stringResource(R.string.trade_no_estimate)
                    Text(stringResource(label), style = MaterialTheme.typography.titleSmall)
                    GameMetric(R.string.game_payout, payout?.let { usd(it) } ?: dash)
                    GameMetric(R.string.venture_pnl, payout?.let { usd(it - amount) } ?: dash)
                }
            }
        },
        confirmButton = {
            Button(onClick = { amount?.let(onInvest) }, enabled = enabled && amount != null, shape = gameShape) {
                Text(stringResource(R.string.venture_invest))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.trade_cancel)) }
        },
    )
}

@Composable
private fun InvestmentHeader(investment: InvestmentReceipt) {
    Text(investment.name, style = MaterialTheme.typography.titleMedium)
    GameMetric(R.string.venture_category, ventureLabel(investment.category))
    GameMetric(R.string.venture_amount, usd(investment.amountUsd))
    GameMetric(R.string.venture_maturity, stringResource(R.string.game_event_day, investment.maturityDay))
}

@Composable
private fun ventureLabel(code: String): String {
    val label = when (code) {
        "ESTABLISHED" -> R.string.venture_established
        "GROWTH" -> R.string.venture_growth
        "MOONSHOT" -> R.string.venture_moonshot
        "SUCCESS" -> R.string.venture_success
        "PARTIAL_LOSS" -> R.string.venture_partial_loss
        "FAILURE" -> R.string.venture_failure
        else -> return code
    }
    return stringResource(label)
}

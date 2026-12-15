package com.am24.packmybag.presentation.game

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.am24.packmybag.R
import com.am24.packmybag.presentation.elements.GameAction
import com.am24.packmybag.presentation.elements.GameIcon
import com.am24.packmybag.presentation.elements.GameSection
import com.am24.packmybag.presentation.elements.gameDivider
import com.am24.packmybag.presentation.elements.gameShape
import com.am24.packmybag.presentation.elements.gameSurface
import com.am24.packmybag.data.game.*
import com.am24.packmybag.ui.theme.CodaFontFamily
import com.am24.packmybag.ui.theme.buttonGreen
import com.am24.packmybag.ui.theme.buttonRed
import com.am24.packmybag.ui.theme.darkBlue
import com.am24.packmybag.ui.theme.lightBlue
import java.math.BigDecimal
import java.text.DecimalFormatSymbols

@Composable
internal fun VenturesScreen(model: VenturesViewModel, state: GameUiState) {
    RunReadPage(model, state.revision, R.string.game_ventures) { overview ->
        val activeGame = state.game?.status == "ACTIVE" && state.result == null
        val locked = overview.active.fold(BigDecimal.ZERO) { sum, receipt -> sum + receipt.amountUsd }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            VentureStat(R.string.game_cash, usd(overview.cashBalanceUsd), Modifier.weight(1f))
            VentureStat(R.string.game_locked_capital, usd(locked), Modifier.weight(1f), accent = lightBlue)
        }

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
            } else {
                VentureNote(R.drawable.ic_stocks, stringResource(R.string.venture_unavailable))
            }

            val upcoming = overview.categories.filter { it.firstDay > overview.currentDay }.sortedBy { it.firstDay }
            if (upcoming.isNotEmpty()) {
                VentureNote(
                    R.drawable.ic_achievement_lock,
                    upcoming.map { terms ->
                        stringResource(R.string.venture_locked_stage, ventureLabel(terms.category), terms.firstDay)
                    }.joinToString("\n"),
                )
            }
        }

        HorizontalDivider(color = gameDivider)
        GameSection(stringResource(R.string.venture_active))
        if (overview.active.isEmpty()) {
            VentureNote(R.drawable.ic_achievement_time, stringResource(R.string.venture_no_active))
        }
        overview.active.forEach { investment ->
            GamePanel {
                InvestmentHeader(investment, usd(investment.amountUsd))
                val duration = investment.maturityDay - investment.investedDay + 1
                val elapsed = (overview.currentDay - investment.investedDay).coerceIn(0, duration)
                if (activeGame) {
                    Text(stringResource(R.string.venture_progress, elapsed, duration),
                        style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(
                        progress = { elapsed.toFloat() / duration },
                        modifier = Modifier.fillMaxWidth(),
                        color = lightBlue,
                    )
                } else {
                    Text(stringResource(R.string.venture_unsettled), style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        HorizontalDivider(color = gameDivider)
        GameSection(stringResource(R.string.venture_history))
        if (overview.completed.isEmpty()) {
            VentureNote(R.drawable.ic_achievement_check, stringResource(R.string.venture_no_history))
        }
        overview.completed.sortedByDescending { it.investment.maturityDay }.forEach { result ->
            val pnl = result.payoutUsd - result.investment.amountUsd
            GamePanel {
                InvestmentHeader(result.investment, usd(result.investment.amountUsd))
                HorizontalDivider(color = gameDivider)
                VentureBadge(ventureLabel(result.outcome), changeColor(pnl))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    VentureStat(R.string.game_payout, usd(result.payoutUsd), Modifier.weight(1f))
                    VentureStat(R.string.venture_pnl, signedUsd(pnl), Modifier.weight(1f), changeColor(pnl))
                }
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
    Column(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(darkBlue, gameSurface)), gameShape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            GameIcon(R.drawable.ic_stocks, lightBlue)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.venture_current_offer), style = MaterialTheme.typography.labelMedium, color = lightBlue)
                GameSection(offer.name)
            }
        }
        VentureBadge(ventureLabel(offer.category), lightBlue)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            VentureStat(R.string.game_duration, stringResource(R.string.game_days, terms.durationDays), Modifier.weight(1f))
            VentureStat(R.string.venture_expiry, stringResource(R.string.game_event_day, offer.availableUntilDay), Modifier.weight(1f))
        }
        if (offer.lastInvestmentDay < offer.availableUntilDay) {
            VentureStat(R.string.venture_last_entry, stringResource(R.string.game_event_day, offer.lastInvestmentDay))
        }
        HorizontalDivider(color = gameDivider)
        Text(stringResource(R.string.venture_outcomes), style = MaterialTheme.typography.titleSmall)
        terms.outcomes().forEach { (label, odds) ->
            val accent = outcomeColor(label)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                    Text(
                        stringResource(
                            R.string.venture_odds_values,
                            percent(odds.probability.movePointRight(2)),
                            odds.payoutMultiplier.stripTrailingZeros().toPlainString(),
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = accent,
                    )
                }
                LinearProgressIndicator(
                    progress = { odds.probability.toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = accent,
                    trackColor = accent.copy(alpha = 0.15f),
                    drawStopIndicator = {},
                )
            }
        }
        restriction?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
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
                    HorizontalDivider(color = gameDivider)
                    VentureBadge(stringResource(label), outcomeColor(label))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VentureStat(R.string.game_payout, payout?.let { usd(it) } ?: dash, Modifier.weight(1f))
                        VentureStat(R.string.venture_pnl, payout?.let { signedUsd(it - amount) } ?: dash, Modifier.weight(1f))
                    }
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
private fun InvestmentHeader(investment: InvestmentReceipt, amount: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(investment.name, style = MaterialTheme.typography.titleMedium)
            Text(ventureLabel(investment.category), color = lightBlue, style = MaterialTheme.typography.labelMedium)
        }
        VentureStat(R.string.venture_principal, amount, alignment = Alignment.End)
    }
    GameMetric(R.string.venture_maturity, stringResource(R.string.game_event_day, investment.maturityDay))
}

@Composable
private fun VentureStat(
    label: Int,
    value: String,
    modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.onSurface,
    alignment: Alignment.Horizontal = Alignment.Start,
) {
    Column(modifier, horizontalAlignment = alignment, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontFamily = CodaFontFamily, style = MaterialTheme.typography.titleMedium, color = accent)
    }
}

@Composable
private fun VentureBadge(text: String, accent: Color) {
    Text(
        text,
        Modifier.background(accent.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelMedium,
        color = accent,
    )
}

@Composable
private fun VentureNote(icon: Int, message: String) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GameIcon(icon, lightBlue)
        Text(message, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium)
    }
}

private fun outcomeColor(label: Int): Color = when (label) {
    R.string.venture_success -> buttonGreen
    R.string.venture_failure -> buttonRed
    else -> Color(0xFFE8C76A)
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

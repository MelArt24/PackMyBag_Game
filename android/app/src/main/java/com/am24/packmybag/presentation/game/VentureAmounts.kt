package com.am24.packmybag.presentation.game

import com.am24.packmybag.R
import com.am24.packmybag.data.game.VentureOffer
import com.am24.packmybag.data.game.VentureOdds
import com.am24.packmybag.data.game.VentureTerms
import com.am24.packmybag.data.game.Ventures
import java.math.BigDecimal
import java.math.RoundingMode

internal val minimumInvestment = BigDecimal("100.00")
private val maximumInvestment = BigDecimal("3000.00")
private const val maxActiveInvestments = 3
private val usdInput = Regex("[0-9]{1,4}(?:[.][0-9]{1,2})?")

internal fun investmentMaximum(cash: BigDecimal): BigDecimal = cash.min(maximumInvestment)

internal fun investmentAmount(input: String, cash: BigDecimal, separator: Char = '.'): BigDecimal? =
    input.trim().replace(separator, '.').takeIf(usdInput::matches)?.toBigDecimal()
        ?.takeIf { it.isAllowedInvestment(cash) }
        ?.setScale(2)

internal fun BigDecimal.isAllowedInvestment(cash: BigDecimal): Boolean =
    scale() <= 2 && this in minimumInvestment..investmentMaximum(cash)

internal fun Ventures.investmentRestriction(offer: VentureOffer): Int? = when {
    currentDay !in offer.availableFromDay..minOf(offer.availableUntilDay, offer.lastInvestmentDay) ->
        R.string.venture_unavailable
    active.size >= maxActiveInvestments -> R.string.venture_limit
    cashBalanceUsd < minimumInvestment -> R.string.venture_insufficient_cash
    else -> null
}

internal fun VentureTerms.outcomes(): List<Pair<Int, VentureOdds>> = listOf(
    R.string.venture_success to success,
    R.string.venture_partial_loss to partialLoss,
    R.string.venture_failure to failure,
)

internal fun VentureOdds.payout(amount: BigDecimal): BigDecimal =
    (amount * payoutMultiplier).setScale(2, RoundingMode.HALF_UP)

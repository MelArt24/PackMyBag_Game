package com.am24.ventures

import com.am24.game.config.*
import com.am24.game.market.MarketRandom
import com.am24.game.market.Mechanic
import com.am24.progression.ProgressionAward
import com.am24.simulation.GameError
import com.am24.simulation.LockedSimulation
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID

internal data class Offer(
    val id: UUID, val template: StartupTemplate, val from: Int, val until: Int,
    val investment: Investment? = null,
) {
    fun available(day: Int) = investment == null && day in from..until &&
        day >= template.category.firstDay && template.category.maturity(day) <= StartupConfig.LAST_MATURITY_DAY
}

internal data class Order(val request: UUID, val offer: UUID, val day: Int, val amount: BigDecimal)
internal data class Investment(
    val id: UUID, val order: Order, val maturity: Int, val result: Settlement? = null,
    val progression: ProgressionAward? = null,
)
internal data class Settlement(val outcome: String, val payout: BigDecimal)

internal fun StartupCategory.maturity(day: Int) = day + termDays - 1

internal fun nextTemplate(seed: Long, day: Int, previous: StartupTemplate?): StartupTemplate? {
    val offset = day - StartupConfig.firstOfferDay
    if (offset < 0 || offset % StartupConfig.OFFER_INTERVAL_DAYS != 0) return null
    val choices = StartupConfig.templates.filter {
        it != previous && day >= it.category.firstDay && it.category.maturity(day) <= StartupConfig.LAST_MATURITY_DAY
    }
    if (choices.isEmpty()) return null
    val draw = MarketRandom(seed, day, Mechanic.STARTUP_OFFER)
    return choices[draw.sample(BigDecimal.ZERO..choices.lastIndex.toBigDecimal(), 0).intValueExact()]
}

internal fun invest(
    run: LockedSimulation, offers: List<Offer>, order: Order, persist: (Investment) -> ProgressionAward?,
): Investment {
    val investments = offers.mapNotNull { it.investment }
    investments.find { it.order.request == order.request }?.let {
        if (it.order != order) throw GameError("REQUEST_ID_REUSED")
        return it
    }
    if (!run.active) throw GameError("GAME_INACTIVE")
    if (order.day != run.day) throw GameError("STALE_DAY")
    if (order.amount.scale() != GameConfig.USD_SCALE ||
        order.amount !in StartupConfig.minimumInvestmentUsd..StartupConfig.maximumInvestmentUsd
    ) throw GameError("INVALID_AMOUNT")
    val offer = offers.singleOrNull { it.id == order.offer && it.available(run.day) }
        ?: throw GameError("OFFER_UNAVAILABLE")
    if (investments.count { it.result == null } >= StartupConfig.MAX_ACTIVE_INVESTMENTS)
        throw GameError("INVESTMENT_LIMIT")
    if (run.cashBalanceUsd < order.amount) throw GameError("INSUFFICIENT_CASH")
    val investment = Investment(UUID.randomUUID(), order, offer.template.category.maturity(run.day))
    return investment.copy(progression = persist(investment))
}

internal fun StartupCategory.settle(amount: BigDecimal, draw: BigDecimal): Settlement {
    val (name, terms) = when {
        draw < success.probability -> "SUCCESS" to success
        draw < success.probability + partialLoss.probability -> "PARTIAL_LOSS" to partialLoss
        else -> "FAILURE" to failure
    }
    return Settlement(name, (amount * terms.payoutMultiplier).setScale(GameConfig.USD_SCALE, RoundingMode.HALF_UP))
}

internal fun Offer.resolve(seed: Long, day: Int): Investment? {
    val active = investment?.takeIf { it.result == null && it.maturity == day } ?: return null
    // Offer start is unique within the run and independent of database-generated IDs.
    val draw = MarketRandom(seed, day, Mechanic.STARTUP_OUTCOME, from.toString()).probability()
    return active.copy(result = template.category.settle(active.order.amount, draw))
}

package com.am24.game.events

import com.am24.game.config.*
import com.am24.game.market.*
import java.math.BigDecimal
import java.math.RoundingMode.HALF_UP

internal data class GameEvent(
    val type: EventTemplate,
    val ticker: String? = null,
    val sector: Sector? = null,
    val effectRate: BigDecimal? = null,
    val cashLossUsd: BigDecimal? = null,
) {
    fun modifiers(market: MarketState): Map<String, BigDecimal> {
        if (type == EventTemplate.BANKRUPTCY || effectRate == null) return emptyMap()
        return market.assets.filter { (symbol, asset) ->
            asset.status == AssetStatus.ACTIVE && (ticker == null || symbol == ticker) &&
                (sector == null || asset.sector == sector)
        }.mapValues { effectRate }
    }
}

internal object RandomEventEngine {
    fun generate(seed: Long, day: Int, market: MarketState, cash: BigDecimal): GameEvent? {
        val stage = DifficultyConfig.forDay(day)
        val random = MarketRandom(seed, day, Mechanic.EVENT)
        if (random.probability() >= stage.eventProbability) return null
        val negative = random.probability() < stage.negativeEventProbability
        val active = market.assets.filterValues { it.status == AssetStatus.ACTIVE }.toSortedMap()
        val bankruptcies = market.assets.size - active.size
        val eligible = EventConfig.templates.filter {
            it.isNegative == negative && EventConfig.isEligible(it, day, bankruptcies) &&
                (it.target == EventTarget.PERSONAL || active.isNotEmpty())
        }.groupBy { it.target }
        if (eligible.isEmpty()) return null

        // Draw a scope once. Extra templates in a scope do not increase its weight.
        val scope = choose(eligible.keys.toList(), random.probability()) { EventConfig.targetWeights.getValue(it) }
        val options = eligible.getValue(scope)
        val type = if (EventTemplate.BANKRUPTCY in options) {
            if (random.probability() < EventConfig.bankruptcyProbability) EventTemplate.BANKRUPTCY
            else EventTemplate.CORPORATE_SCANDAL
        } else options.single()
        type.cashLossUsd?.let { range ->
            return GameEvent(type, cashLossUsd = random.sample(range, GameConfig.USD_SCALE).min(cash))
        }

        val ticker = if (scope == EventTarget.COMPANY) {
            choose(active.keys.toList(), random.probability()) { symbol ->
                if (type == EventTemplate.BANKRUPTCY)
                    EventConfig.bankruptcyTargetWeights.getValue(active.getValue(symbol).risk).toBigDecimal()
                else BigDecimal.ONE
            }
        } else null
        val sector = if (scope == EventTarget.SECTOR) {
            choose(active.values.map { it.sector }.distinct().sorted(), random.probability()) { BigDecimal.ONE }
        } else null
        val base = random.sample(requireNotNull(type.effectRate))
        val rate = if (type.scalesWithDifficulty) base * stage.negativeEffectMultiplier else base
        return GameEvent(type, ticker, sector, rate.setScale(GameConfig.RATE_SCALE, HALF_UP))
    }

    private fun <T> choose(items: List<T>, draw: BigDecimal, weight: (T) -> BigDecimal): T {
        var remaining = draw * items.sumOf(weight)
        for (item in items) {
            remaining -= weight(item)
            if (remaining.signum() < 0) return item
        }
        error("No positive event weights")
    }
}

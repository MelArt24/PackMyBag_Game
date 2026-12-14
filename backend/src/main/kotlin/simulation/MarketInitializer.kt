package com.am24.simulation

import com.am24.game.config.DifficultyConfig
import com.am24.game.config.GameConfig
import com.am24.game.config.MarketConfig
import com.am24.game.config.MarketTrend
import java.math.BigDecimal
import java.util.SplittableRandom

internal data class Trend(val rate: BigDecimal, val days: Int)
internal data class GlobalTrend(val direction: MarketTrend, val trend: Trend)

// One stream per game. Draw the global trend first, then companies in ticker order.
internal class MarketInitializer(seed: Long) {
    private val random = SplittableRandom(seed)

    fun global(day: Int): GlobalTrend {
        val weights = DifficultyConfig.forDay(day).trendProbabilities
        var draw = BigDecimal.valueOf(random.nextDouble())
        for ((direction, probability) in weights) {
            if (draw < probability) {
                return GlobalTrend(direction, trend(MarketConfig.globalTrendRates.getValue(direction), MarketConfig.globalTrendDays))
            }
            draw -= probability
        }
        error("Incomplete trend probabilities")
    }

    fun company(): Trend = trend(MarketConfig.companyTrendRates, MarketConfig.companyTrendDays)

    private fun trend(rates: ClosedRange<BigDecimal>, days: IntRange) =
        Trend(sample(rates), random.nextInt(days.first, days.last + 1))

    private fun sample(range: ClosedRange<BigDecimal>): BigDecimal {
        val scale = GameConfig.RATE_SCALE
        val min = range.start.movePointRight(scale).intValueExact()
        val max = range.endInclusive.movePointRight(scale).intValueExact()
        return BigDecimal.valueOf(random.nextInt(min, max + 1).toLong(), scale)
    }
}

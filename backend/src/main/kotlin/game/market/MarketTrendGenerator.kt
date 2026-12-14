package com.am24.game.market

import com.am24.game.config.DifficultyConfig
import com.am24.game.config.MarketConfig
import com.am24.game.config.MarketTrend

internal object MarketTrendGenerator {
    fun generate(seed: Long, day: Int): GlobalTrend {
        val weights = DifficultyConfig.forDay(day).trendProbabilities
        val random = MarketRandom(seed, day, Mechanic.GLOBAL)
        var draw = random.probability()
        for (direction in MarketTrend.entries) {
            draw -= weights.getValue(direction)
            if (draw.signum() < 0) {
                val rates = MarketConfig.globalTrendRates.getValue(direction)
                return GlobalTrend(direction, random.trend(rates, MarketConfig.globalTrendDays))
            }
        }
        error("Incomplete trend probabilities")
    }
}

package com.am24.game.market

import com.am24.game.config.DifficultyConfig
import com.am24.game.config.MarketConfig
import java.math.BigDecimal

internal object MarketSimulationEngine {
    fun resolve(
        seed: Long,
        completedDay: Int,
        current: MarketState,
        eventModifiers: Map<String, BigDecimal> = emptyMap(),
        bankruptcy: String? = null,
    ): MarketState {
        val difficulty = DifficultyConfig.forDay(completedDay)
        require(current.assets.keys.containsAll(eventModifiers.keys)) { "Unknown event ticker" }
        require(bankruptcy == null || current.assets[bankruptcy]?.status == AssetStatus.ACTIVE)
        val global = if (current.global.trend.days == 0) {
            MarketTrendGenerator.generate(seed, completedDay)
        } else current.global

        val assets = current.assets.mapValues { (ticker, asset) ->
            if (asset.status == AssetStatus.BANKRUPT) return@mapValues asset
            if (ticker == bankruptcy) return@mapValues asset.copy(
                price = MarketConfig.bankruptPriceUsd, status = AssetStatus.BANKRUPT,
            )
            val company = if (asset.trend.days == 0) {
                CompanyTrendGenerator.generate(seed, completedDay, ticker)
            } else asset.trend
            val limit = MarketConfig.volatilityAmplitude.getValue(asset.risk) * difficulty.volatilityMultiplier
            val volatility = MarketRandom(seed, completedDay, Mechanic.VOLATILITY, ticker).sample(-limit..limit)
            val price = MarketPriceCalculator.calculate(
                asset.price, global.trend.rate, company.rate, volatility,
                eventModifiers.getOrDefault(ticker, BigDecimal.ZERO),
            )
            asset.copy(price = price, trend = company.consumeDay())
        }
        return MarketState(global.copy(trend = global.trend.consumeDay()), assets)
    }
}

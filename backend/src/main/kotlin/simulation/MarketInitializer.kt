package com.am24.simulation

import com.am24.game.market.CompanyTrendGenerator
import com.am24.game.market.MarketTrendGenerator

internal class MarketInitializer(private val seed: Long) {
    fun global(day: Int) = MarketTrendGenerator.generate(seed, day)

    fun company(ticker: String) = CompanyTrendGenerator.generate(seed, 1, ticker)
}

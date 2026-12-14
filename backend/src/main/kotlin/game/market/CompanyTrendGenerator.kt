package com.am24.game.market

import com.am24.game.config.MarketConfig

internal object CompanyTrendGenerator {
    fun generate(seed: Long, day: Int, ticker: String): Trend =
        MarketRandom(seed, day, Mechanic.COMPANY, ticker)
            .trend(MarketConfig.companyTrendRates, MarketConfig.companyTrendDays)
}

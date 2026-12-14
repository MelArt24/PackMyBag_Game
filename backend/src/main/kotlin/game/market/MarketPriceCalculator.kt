package com.am24.game.market

import com.am24.game.config.GameConfig
import com.am24.game.config.MarketConfig
import java.math.BigDecimal
import java.math.RoundingMode

internal object MarketPriceCalculator {
    fun calculate(
        current: BigDecimal,
        market: BigDecimal,
        company: BigDecimal,
        volatility: BigDecimal,
        event: BigDecimal = BigDecimal.ZERO,
    ): BigDecimal {
        require(current.signum() >= 0)
        if (current.signum() == 0) return MarketConfig.bankruptPriceUsd
        val change = (market + company + volatility + event).coerceIn(MarketConfig.dailyChangeLimits)
        return (current * (BigDecimal.ONE + change))
            .max(MarketConfig.minimumActivePriceUsd)
            .setScale(GameConfig.USD_SCALE, RoundingMode.HALF_UP)
    }
}

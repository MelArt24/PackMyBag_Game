package com.am24.game.market

import com.am24.game.config.MarketTrend
import com.am24.game.config.RiskLevel
import com.am24.game.config.Sector
import java.math.BigDecimal

internal data class Trend(val rate: BigDecimal, val days: Int) {
    init { require(days >= 0) }

    fun consumeDay() = copy(days = days - 1)
}

internal data class GlobalTrend(val direction: MarketTrend, val trend: Trend)

internal enum class AssetStatus { ACTIVE, BANKRUPT }

internal data class AssetState(
    val price: BigDecimal,
    val risk: RiskLevel,
    val trend: Trend,
    val sector: Sector,
    val status: AssetStatus = AssetStatus.ACTIVE,
) {
    init {
        require(if (status == AssetStatus.ACTIVE) price.signum() > 0 else price.signum() == 0)
    }
}

internal data class MarketState(
    val global: GlobalTrend,
    val assets: Map<String, AssetState>, // keyed by catalog ticker
) {
    init { require(assets.keys.none { it.isBlank() }) }
}

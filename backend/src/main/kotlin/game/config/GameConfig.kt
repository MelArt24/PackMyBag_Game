package com.am24.game.config

import java.math.BigDecimal

// Rates and probabilities are fractions. Rounding policy is still open.
object GameConfig {
    const val ASSET_COUNT = 20
    const val DURATION_DAYS = 60
    const val USD_SCALE = 2
    const val QUANTITY_SCALE = 6
    const val WAC_SCALE = 8
    const val RATE_SCALE = 8

    val initialCapitalUsd = BigDecimal("10000.00")
    val finalVictoryMinimumUsd = BigDecimal("20000.00")
    val earlyDefeatMaximumUsd = BigDecimal("100.00")
    val commissionRate = BigDecimal("0.0025")
    val minimumPurchaseUsd = BigDecimal("1.00")
}

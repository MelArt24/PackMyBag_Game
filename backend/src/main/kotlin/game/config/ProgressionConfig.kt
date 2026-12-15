package com.am24.game.config

object ProgressionConfig {
    val firstProfitEquityUsd = "10500.00".toBigDecimal()
    val firstLossEquityUsd = "9000.00".toBigDecimal()
    const val TRADER_DAY = 25
    const val SURVIVOR_DAY = 49

    const val VICTORY_XP = 100
    const val FULL_LENGTH_LOSS_XP = 30
    const val EARLY_LOSS_XP = 0
    const val ABANDONMENT_XP = 0
}

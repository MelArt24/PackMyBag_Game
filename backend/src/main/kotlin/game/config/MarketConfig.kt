package com.am24.game.config

import java.math.BigDecimal

enum class RiskLevel { LOW, MEDIUM, HIGH }
enum class MarketTrend { BULL, SIDEWAYS, BEAR }

object MarketConfig {
    val globalTrendRates = mapOf(
        MarketTrend.BULL to BigDecimal("0.005")..BigDecimal("0.015"),
        MarketTrend.SIDEWAYS to BigDecimal("-0.003")..BigDecimal("0.003"),
        MarketTrend.BEAR to BigDecimal("-0.015")..BigDecimal("-0.005"),
    )
    val globalTrendDays = 5..10
    val companyTrendRates = BigDecimal("-0.02")..BigDecimal("0.02")
    val companyTrendDays = 3..7
    val volatilityAmplitude = mapOf(
        RiskLevel.LOW to BigDecimal("0.01"),
        RiskLevel.MEDIUM to BigDecimal("0.03"),
        RiskLevel.HIGH to BigDecimal("0.06"),
    )
    val dailyChangeLimits = BigDecimal("-0.60")..BigDecimal("0.60")
    val minimumActivePriceUsd = BigDecimal("0.01")
    val bankruptPriceUsd = BigDecimal("0.00")
}

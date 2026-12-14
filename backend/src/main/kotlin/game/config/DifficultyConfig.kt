package com.am24.game.config

import java.math.BigDecimal

enum class DifficultyStage(
    val days: IntRange,
    val volatilityMultiplier: BigDecimal,
    val eventProbability: BigDecimal,
    val negativeEventProbability: BigDecimal,
    val negativeEffectMultiplier: BigDecimal,
    bull: BigDecimal,
    sideways: BigDecimal,
    bear: BigDecimal,
) {
    BEGINNER(
        1..12, BigDecimal("0.75"), BigDecimal("0.20"), BigDecimal("0.35"), BigDecimal("0.75"),
        BigDecimal("0.60"), BigDecimal("0.25"), BigDecimal("0.15"),
    ),
    INVESTOR(
        13..24, BigDecimal("1"), BigDecimal("0.30"), BigDecimal("0.45"), BigDecimal("1"),
        BigDecimal("0.45"), BigDecimal("0.30"), BigDecimal("0.25"),
    ),
    TRADER(
        25..36, BigDecimal("1.25"), BigDecimal("0.40"), BigDecimal("0.50"), BigDecimal("1.1"),
        BigDecimal("0.40"), BigDecimal("0.30"), BigDecimal("0.30"),
    ),
    EXPERT(
        37..48, BigDecimal("1.5"), BigDecimal("0.50"), BigDecimal("0.55"), BigDecimal("1.25"),
        BigDecimal("0.30"), BigDecimal("0.30"), BigDecimal("0.40"),
    ),
    SURVIVOR(
        49..60, BigDecimal("2"), BigDecimal("0.60"), BigDecimal("0.65"), BigDecimal("1.5"),
        BigDecimal("0.25"), BigDecimal("0.25"), BigDecimal("0.50"),
    );

    // Used only when a new global trend is selected.
    val trendProbabilities = mapOf(
        MarketTrend.BULL to bull,
        MarketTrend.SIDEWAYS to sideways,
        MarketTrend.BEAR to bear,
    )
}

object DifficultyConfig {
    fun forDay(day: Int): DifficultyStage {
        require(day in 1..GameConfig.DURATION_DAYS) { "Invalid game day: $day" }
        return DifficultyStage.entries.single { day in it.days }
    }
}

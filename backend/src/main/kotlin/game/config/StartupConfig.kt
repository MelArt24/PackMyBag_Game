package com.am24.game.config

import java.math.BigDecimal

enum class Sector { TECHNOLOGY, ENERGY, HEALTHCARE, FINANCE, CONSUMER_GOODS }

// Multipliers include the original principal.
data class StartupOutcome(val probability: BigDecimal, val payoutMultiplier: BigDecimal)

enum class StartupCategory(
    val firstDay: Int,
    val termDays: Int,
    val success: StartupOutcome,
    val partialLoss: StartupOutcome,
    val failure: StartupOutcome,
) {
    ESTABLISHED(
        13, 5,
        StartupOutcome(BigDecimal("0.65"), BigDecimal("1.4")),
        StartupOutcome(BigDecimal("0.25"), BigDecimal("0.7")),
        StartupOutcome(BigDecimal("0.10"), BigDecimal.ZERO),
    ),
    GROWTH(
        25, 7,
        StartupOutcome(BigDecimal("0.35"), BigDecimal("2.5")),
        StartupOutcome(BigDecimal("0.30"), BigDecimal("0.5")),
        StartupOutcome(BigDecimal("0.35"), BigDecimal.ZERO),
    ),
    MOONSHOT(
        37, 10,
        StartupOutcome(BigDecimal("0.15"), BigDecimal("5")),
        StartupOutcome(BigDecimal("0.20"), BigDecimal("0.3")),
        StartupOutcome(BigDecimal("0.65"), BigDecimal.ZERO),
    ),
}

enum class StartupTemplate(val displayName: String, val category: StartupCategory, val sector: Sector) {
    CLOUD_NEST("CloudNest", StartupCategory.ESTABLISHED, Sector.TECHNOLOGY),
    GREEN_GRID("GreenGrid", StartupCategory.ESTABLISHED, Sector.ENERGY),
    MEDI_LINK("MediLink", StartupCategory.ESTABLISHED, Sector.HEALTHCARE),
    PAY_BRIDGE("PayBridge", StartupCategory.ESTABLISHED, Sector.FINANCE),
    ECO_PACK("EcoPack", StartupCategory.ESTABLISHED, Sector.CONSUMER_GOODS),
    QUANTUM_WORKS("QuantumWorks", StartupCategory.GROWTH, Sector.TECHNOLOGY),
    SOLAR_NEXT("SolarNext", StartupCategory.GROWTH, Sector.ENERGY),
    GENE_CRAFT("GeneCraft", StartupCategory.GROWTH, Sector.HEALTHCARE),
    FIN_SPHERE("FinSphere", StartupCategory.GROWTH, Sector.FINANCE),
    URBAN_FLOW("UrbanFlow", StartupCategory.GROWTH, Sector.CONSUMER_GOODS),
    NEURAL_FRONTIER("NeuralFrontier", StartupCategory.MOONSHOT, Sector.TECHNOLOGY),
    FUSION_HORIZON("Fusion Horizon", StartupCategory.MOONSHOT, Sector.ENERGY),
    BIO_GENESIS("BioGenesis", StartupCategory.MOONSHOT, Sector.HEALTHCARE),
    QUANTUM_PAY("QuantumPay", StartupCategory.MOONSHOT, Sector.FINANCE),
    FOOD_SYNTH("FoodSynth", StartupCategory.MOONSHOT, Sector.CONSUMER_GOODS),
}

object StartupConfig {
    val categories = StartupCategory.entries
    val templates = StartupTemplate.entries
    val firstOfferDay = StartupCategory.ESTABLISHED.firstDay
    const val OFFER_INTERVAL_DAYS = 3
    const val OFFER_DURATION_DAYS = 3
    const val MAX_OPEN_OFFERS = 1
    const val MAX_ACTIVE_INVESTMENTS = 3
    const val MAX_INVESTMENTS_PER_OFFER = 1
    const val LAST_MATURITY_DAY = GameConfig.DURATION_DAYS
    const val EARLY_EXIT_ALLOWED = false
    val commissionRate = BigDecimal.ZERO
    val minimumInvestmentUsd = BigDecimal("100.00")
    val maximumInvestmentUsd = BigDecimal("3000.00")

    // Open: whether and when an offer may reuse a template in the same run.
}

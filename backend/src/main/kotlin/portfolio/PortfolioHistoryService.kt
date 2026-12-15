package com.am24.portfolio

import kotlinx.serialization.Serializable

@Serializable
internal data class PortfolioHistory(val simulationId: String, val points: List<PortfolioPoint>)

@Serializable
internal data class PortfolioPoint(
    val gameDay: Int,
    val cashBalanceUsd: String,
    val holdingsValueUsd: String,
    val lockedCapitalUsd: String,
    val equityUsd: String,
)

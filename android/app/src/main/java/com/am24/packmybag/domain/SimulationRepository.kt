package com.am24.packmybag.domain

import java.math.BigDecimal

internal data class Simulation(
    val id: String,
    val initialCashUsd: BigDecimal,
    val cashBalanceUsd: BigDecimal,
    val currentDay: Int,
)

internal enum class SimulationProblem {
    Connection,
    Service,
    Conflict,
}

internal class SimulationException(val problem: SimulationProblem) : Exception()

internal interface SimulationRepository {
    suspend fun getActive(sessionId: String): Simulation?
    suspend fun create(sessionId: String): Simulation
}

package com.am24.simulation

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import java.util.UUID

internal class SimulationService(
    private val readActive: (UUID) -> Simulation?,
    private val createSimulation: (UUID, () -> Long) -> Simulation?,
    private val nextSeed: () -> Long = SecureRandom()::nextLong,
) {
    constructor(repository: SimulationRepository) : this(repository::findActive, repository::create)

    suspend fun findActive(userId: UUID): Simulation? = withContext(Dispatchers.IO) {
        readActive(userId)
    }

    suspend fun create(userId: UUID): Simulation? = withContext(Dispatchers.IO) {
        createSimulation(userId, nextSeed)
    }
}

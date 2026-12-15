package com.am24.portfolio

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

internal class PortfolioService(private val repository: PortfolioRepository) {
    suspend fun find(owner: UUID, game: UUID?) = withContext(Dispatchers.IO) {
        repository.find(owner, game)?.let(::calculatePortfolio)
    }

    suspend fun history(owner: UUID, game: UUID?) = withContext(Dispatchers.IO) {
        repository.history(owner, game)
    }
}

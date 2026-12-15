package com.am24.progression

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

internal class ProgressionService(private val repository: ProgressionRepository) {
    suspend fun read(owner: UUID): AccountProgression = withContext(Dispatchers.IO) {
        repository.readProgression(owner)
    }
}

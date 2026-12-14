package com.am24.packmybag.domain

import java.time.Instant

internal data class AccountProfile(
    val userId: String,
    val nickname: String,
    val email: String,
    val createdAt: Instant,
    val progression: Progression,
)

internal data class Progression(
    val totalXp: Long,
    val level: Long,
    val currentLevelMinXp: Long,
    val nextLevelMinXp: Long,
    val xpIntoLevel: Long,
    val xpToNextLevel: Long,
    val xpRequiredForLevel: Long,
    val levelProgress: Double,
    val unlockedAchievements: Int,
    val totalAchievements: Int,
)

internal data class Achievement(
    val code: String,
    val name: String,
    val description: String,
    val xpReward: Long,
    val iconKey: String,
    val unlockedColor: String?,
    val isUnlocked: Boolean,
    val unlockedAt: Instant?,
)

internal data class ProgressionEventResult(
    val newlyUnlockedAchievements: List<Achievement>,
    val progression: Progression,
)

internal enum class ProgressionProblem {
    Connection, SessionExpired, MissingProfile, Service, InvalidEvent, AssetNotFound, UnsupportedAsset,
}

internal class ProgressionException(val problem: ProgressionProblem) : Exception()

internal interface ProgressionRepository {
    suspend fun profile(sessionId: String): AccountProfile
    suspend fun achievements(sessionId: String): List<Achievement>
}

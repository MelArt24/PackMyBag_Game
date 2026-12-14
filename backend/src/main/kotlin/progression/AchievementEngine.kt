package com.am24.progression

import com.am24.portfolio.Portfolio
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Instant
import java.util.UUID

internal class AchievementEngine(
    private val store: ProgressionStore,
    private val activePortfolio: (suspend (UUID) -> Pair<Portfolio, Instant>?)? = null,
    private val clock: Clock = Clock.systemUTC(),
) {
    suspend fun simulationCreated(userId: UUID) {
        award(userId, setOf(AchievementCode.ACCOUNT_OPENED))
    }

    suspend fun tradeCommitted(userId: UUID) {
        evaluate(userId)
    }

    suspend fun snapshotCaptured(userId: UUID, startedAt: Instant, portfolio: Portfolio) {
        award(userId, AchievementRules.duration(startedAt, portfolio.valuedAt) +
            AchievementRules.performance(portfolio))
    }

    suspend fun refresh(userId: UUID): AccountProgression {
        evaluate(userId)
        return read(userId)
    }

    private suspend fun evaluate(userId: UUID) {
        val activity = withContext(Dispatchers.IO) { store.readActivity(userId) }
        val candidates = AchievementRules.account(activity).toMutableSet()
        activePortfolio?.invoke(userId)?.let { (portfolio, startedAt) ->
            candidates += AchievementRules.diversification(portfolio)
            candidates += AchievementRules.performance(portfolio)
            candidates += AchievementRules.duration(startedAt, clock.instant())
        }
        award(userId, candidates)
    }

    private suspend fun read(userId: UUID): AccountProgression =
        withContext(Dispatchers.IO) { store.readProgression(userId) }

    private suspend fun award(userId: UUID, candidates: Set<AchievementCode>): List<Achievement> =
        if (candidates.isEmpty()) emptyList() else withContext(Dispatchers.IO) { store.unlock(userId, candidates) }
}

private val progressionLogger = LoggerFactory.getLogger(AchievementEngine::class.java)

internal suspend fun evaluateProgressionSafely(trigger: String, evaluate: suspend () -> Unit) {
    try {
        evaluate()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        progressionLogger.warn("Achievement evaluation failed after {} ({})", trigger, failure.javaClass.simpleName)
    }
}

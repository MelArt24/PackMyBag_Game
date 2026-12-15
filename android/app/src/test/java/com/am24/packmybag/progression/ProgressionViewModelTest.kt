package com.am24.packmybag.progression

import com.am24.packmybag.data.game.AchievementUnlock
import com.am24.packmybag.data.game.ProgressionAward

import com.am24.packmybag.domain.*
import com.am24.packmybag.presentation.progression.ProgressionBanner
import com.am24.packmybag.presentation.progression.ProgressionViewModel
import java.time.Instant
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class ProgressionViewModelTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val session = MutableStateFlow<String?>(null)
    private val pollTicks = Channel<Unit>(Channel.UNLIMITED)
    private val backend = FakeProgression()
    private val model = ProgressionViewModel(session, backend, scope) { pollTicks.receive() }
    private val state get() = model.state.value

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun establishesBaselineAndQueuesNewCodesBeforeFinalLevel() {
        val existing = unlock("EXISTING")
        backend.catalog = { listOf(existing) }
        backend.current = progress(1, 1)
        session.value = "first"
        assertTrue(state.queue.isEmpty())

        val first = unlock("FIRST")
        val second = unlock("SECOND")
        backend.catalog = { listOf(existing, second, first) }
        backend.current = progress(3, 3)
        model.refresh("first")
        val expected = listOf(ProgressionBanner.Unlock(first), ProgressionBanner.Unlock(second), ProgressionBanner.LevelUp(3))
        assertEquals(expected, state.queue)
        model.refresh("first")
        assertEquals(expected, state.queue)
        model.dismiss("first", expected.first())
        assertEquals(expected.drop(1), state.queue)
    }

    @Test
    fun tradeAwardQueuesUnlockOnceAndSurvivesAnOlderCatalogResponse() {
        session.value = "first"
        val earned = unlock("TRADE")
        val award = ProgressionAward(
            listOf(AchievementUnlock(
                earned.code, earned.name, earned.description, earned.xpReward.toInt(),
                earned.iconKey, earned.unlockedColor, earned.unlockedAt.toString(),
            )), 1, 1, 1, 1,
        )
        model.recordOperationAward("previous-session", award)
        assertTrue(state.queue.isEmpty())
        model.recordOperationAward("first", award)
        model.recordOperationAward("first", award)
        model.refresh("first")
        assertEquals(listOf(ProgressionBanner.Unlock(earned)), state.queue)
        assertEquals(listOf(earned), state.catalog)
        model.dismiss("first", ProgressionBanner.Unlock(earned))
        model.recordOperationAward("first", award)
        assertTrue(state.queue.isEmpty())
    }

    @Test
    fun defersLevelUntilCatalogCatchesUpWithProfile() {
        session.value = "first"
        backend.current = progress(3, 1)
        model.refresh("first")
        assertEquals(3L, state.progression?.level)
        assertTrue(state.queue.isEmpty())
        val earned = unlock("NEW")
        backend.catalog = { listOf(earned) }
        model.refresh("first")
        assertEquals(listOf(ProgressionBanner.Unlock(earned), ProgressionBanner.LevelUp(3)), state.queue)
    }

    @Test
    fun coalescesRefreshesAndFollowsUpAfterSuccessfulMutations() {
        val pending = CompletableDeferred<List<Achievement>>()
        backend.catalog = { pending.await() }
        session.value = "first"
        model.refresh("first")
        model.refresh("first", afterMutation = true)
        model.refresh("first", afterMutation = true)
        assertEquals(1, backend.catalogCalls)
        pending.complete(emptyList())
        assertEquals(2, backend.catalogCalls)
        assertFalse(state.refreshing)
    }

    @Test
    fun preservesProfileAndCatalogIndependentlyOnFailure() {
        val earned = unlock("EXISTING")
        backend.catalog = { listOf(earned) }
        session.value = "first"
        backend.profileProblem = ProgressionProblem.MissingProfile
        backend.catalog = { emptyList() }
        model.refresh("first")
        assertEquals("first", state.profile?.userId)
        assertEquals(ProgressionProblem.MissingProfile, state.profileProblem)
        assertNull(state.catalogProblem)

        backend.profileProblem = null
        backend.catalog = { throw ProgressionException(ProgressionProblem.Connection) }
        model.refresh("first")
        assertNull(state.profileProblem)
        assertEquals(listOf(earned), state.catalog)
        assertEquals(ProgressionProblem.Connection, state.catalogProblem)
    }

    @Test
    fun stopsPollingWhenForegroundCollectionEndsAndWhenSignedOut() {
        session.value = "first"
        val foreground = scope.launch { model.pollWhileForeground() }
        val started = backend.catalogCalls
        pollTicks.trySend(Unit)
        assertEquals(started + 1, backend.catalogCalls)
        foreground.cancel()
        pollTicks.trySend(Unit)
        assertEquals(started + 1, backend.catalogCalls)

        session.value = null
        scope.launch { model.pollWhileForeground() }
        pollTicks.trySend(Unit)
        assertEquals(started + 1, backend.catalogCalls)
        session.value = "second"
        assertTrue(backend.catalogCalls > started + 1)
    }

    @Test
    fun rejectsObsoleteResponsesAndClearsQueueOnLogout() {
        lateinit var result: Continuation<List<Achievement>>
        backend.catalog = { id -> if (id == "first") suspendCoroutine { result = it } else emptyList() }
        session.value = "first"
        session.value = "second"
        result.resume(listOf(unlock("FIRST_ACCOUNT")))
        assertEquals("second", state.profile?.userId)
        assertEquals(emptyList<Achievement>(), state.catalog)
        assertTrue(state.queue.isEmpty())

        backend.catalog = { listOf(unlock("SECOND_ACCOUNT")) }
        backend.current = progress(2, 1)
        model.refresh("second")
        assertEquals(2, state.queue.size)
        session.value = null
        assertTrue(state.queue.isEmpty())
        assertNull(state.profile)
        assertNull(state.catalog)
    }

    private class FakeProgression : ProgressionRepository {
        var current = progress(1, 0)
        var catalog: suspend (String) -> List<Achievement> = { emptyList() }
        var profileProblem: ProgressionProblem? = null
        var catalogCalls = 0
        var submissions = 0

        override suspend fun profile(sessionId: String): AccountProfile {
            profileProblem?.let { throw ProgressionException(it) }
            return AccountProfile(sessionId, "Investor", "test@example.com", Instant.EPOCH, current)
        }

        override suspend fun achievements(sessionId: String): List<Achievement> {
            catalogCalls++
            return catalog(sessionId)
        }

    }
}

private fun progress(level: Long, unlocked: Int) =
    Progression(20, level, 0, 100, 20, 80, 100, 0.2, unlocked, 12)

private fun unlock(code: String) =
    Achievement(code, code, "Description", 20, "icon", null, true, Instant.EPOCH)

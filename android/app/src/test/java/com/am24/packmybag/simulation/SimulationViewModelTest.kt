package com.am24.packmybag.simulation

import com.am24.packmybag.domain.Simulation
import com.am24.packmybag.domain.SimulationException
import com.am24.packmybag.domain.SimulationProblem
import com.am24.packmybag.domain.SimulationRepository
import com.am24.packmybag.presentation.simulation.SimulationStatus
import com.am24.packmybag.presentation.simulation.SimulationViewModel
import java.math.BigDecimal
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SimulationViewModelTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val session = MutableStateFlow<String?>(null)
    private val repository = FakeRepository()
    private val model = SimulationViewModel(session, repository, scope)
    private val status get() = model.state.value?.status
    private val active = Simulation(
        "550e8400-e29b-41d4-a716-446655440001",
        BigDecimal("100.00"),
        BigDecimal("0.00"),
        1,
    )

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun zeroCashIsActiveAndLogoutClearsState() {
        repository.lookup = { active }
        session.value = "first"
        assertEquals(SimulationStatus.Active(active), status)
        session.value = null
        assertNull(model.state.value)
        repository.lookup = { null }
        session.value = "second"
        assertEquals(SimulationStatus.ReadyToStart(), status)
    }

    @Test
    fun successfulCreationAcceptsOneSubmissionWhilePending() {
        session.value = "first"
        assertEquals(SimulationStatus.ReadyToStart(), status)
        val result = CompletableDeferred<Simulation>()
        repository.post = { result.await() }
        model.create("first")
        model.create("first")
        assertEquals(SimulationStatus.ReadyToStart(submitting = true), status)
        assertEquals(listOf("first"), repository.creations)
        result.complete(active)
        assertEquals(SimulationStatus.Active(active), status)
    }

    @Test
    fun lookupFailuresRequireRetryBeforeSelection() {
        repository.lookup = { throw SimulationException(SimulationProblem.Connection) }
        session.value = "first"
        model.create("first")
        assertEquals(SimulationStatus.Failed(SimulationProblem.Connection), status)
        assertEquals(emptyList<String>(), repository.creations)

        repository.lookup = { throw SimulationException(SimulationProblem.Service) }
        model.retry("first")
        assertEquals(SimulationStatus.Failed(SimulationProblem.Service), status)

        repository.lookup = { null }
        model.retry("first")
        assertEquals(SimulationStatus.ReadyToStart(), status)
    }

    @Test
    fun conflictRecoversWithExistingSimulation() {
        session.value = "first"
        repository.post = { throw SimulationException(SimulationProblem.Conflict) }
        repository.lookup = { active }
        model.create("first")
        assertEquals(listOf("first", "first"), repository.lookups)
        assertEquals(SimulationStatus.Active(active), status)
    }

    @Test
    fun uncertainCreationBlocksAnotherPostUntilLookupConfirmsAbsence() {
        session.value = "first"
        repository.post = { throw SimulationException(SimulationProblem.Connection) }
        repository.lookup = { throw SimulationException(SimulationProblem.Service) }
        model.create("first")
        assertEquals(SimulationStatus.Failed(SimulationProblem.Service), status)
        model.create("first")
        assertEquals(1, repository.creations.size)

        repository.lookup = { null }
        model.retry("first")
        assertEquals(SimulationStatus.ReadyToStart(), status)
    }

    @Test
    fun lateResultAndCallbacksFromPreviousSessionAreIgnored() {
        lateinit var lateResult: Continuation<Simulation?>
        repository.lookup = { id ->
            if (id == "first") suspendCoroutine { lateResult = it } else null
        }
        session.value = "first"
        assertEquals(SimulationStatus.Loading, status)
        session.value = null
        assertNull(model.state.value)
        session.value = "second"
        lateResult.resume(active)
        model.create("first")
        assertEquals("second", model.state.value?.sessionId)
        assertEquals(SimulationStatus.ReadyToStart(), status)
        assertEquals(emptyList<String>(), repository.creations)
    }

    private class FakeRepository : SimulationRepository {
        val lookups = mutableListOf<String>()
        val creations = mutableListOf<String>()
        var lookup: suspend (String) -> Simulation? = { null }
        var post: suspend () -> Simulation = { error("Unexpected creation request") }

        override suspend fun getActive(sessionId: String): Simulation? {
            lookups += sessionId
            return lookup(sessionId)
        }

        override suspend fun create(sessionId: String): Simulation {
            creations += sessionId
            return post()
        }
    }
}

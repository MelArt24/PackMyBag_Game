package com.am24.packmybag.presentation.game

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.am24.packmybag.audio.GameSound
import com.am24.packmybag.audio.OperationSound
import com.am24.packmybag.audio.hasNewAchievements
import com.am24.packmybag.audio.sound
import com.am24.packmybag.data.game.*
import com.am24.packmybag.domain.AuthException
import com.am24.packmybag.domain.AuthProblem
import java.math.BigDecimal
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class GameUiState(
    val sessionId: String? = null,
    val game: Game? = null,
    val portfolio: Portfolio? = null,
    val result: GameResult? = null,
    val report: DailyReport? = null,
    val latestNews: DailyReport? = null,
    val lastReportedDay: Int = 0,
    val busy: Boolean = true,
    val synchronized: Boolean = false,
    val retryPending: Boolean = false,
    val error: String? = null,
    val revision: Int = 0,
) {
    val showResult get() = result != null && report == null
    val canStart get() = synchronized && !busy && !retryPending && report == null &&
        (game == null || result != null)
    val canMutate get() = synchronized && !busy && !retryPending &&
        game?.status == "ACTIVE" && result == null && report == null
}

internal class GameViewModel(
    val session: StateFlow<String?>,
    val repository: GameRepository,
    private val onGameChanged: (String) -> Unit = {},
    scope: CoroutineScope? = null,
    private val onOperationAward: (String, ProgressionAward) -> Unit = { _, _ -> },
    private val playSounds: (List<GameSound>) -> Unit = {},
) : ViewModel() {
    private val workScope = scope ?: viewModelScope
    private val mutableState = MutableStateFlow(GameUiState())
    val state = mutableState.asStateFlow()
    private var job: Job? = null
    private var pending: (suspend (String) -> Unit)? = null

    init {
        workScope.launch {
            session.collect { id ->
                job?.cancel()
                pending = null
                mutableState.value = GameUiState(sessionId = id, busy = false)
                if (id != null) refresh()
            }
        }
    }

    fun refresh() = runOperation { id ->
        val error = synchronize(id)
        onGameChanged(id)
        update { it.copy(error = error) }
    }

    fun create() {
        val current = state.value
        if (!current.canStart || pending != null) return
        runOperation { id ->
            val failure = gameFailure {
                val created = repository.create(id)
                ensureSession(id)
                adopt(created)
                created.progression?.let { onOperationAward(id, it) }
                if (created.progression.hasNewAchievements) playSounds(listOf(GameSound.Achievement))
            }
            val syncError = synchronize(id)
            onGameChanged(id)
            update { it.copy(error = syncError ?: failure?.message?.takeIf { state.value.game == current.game }) }
        }
    }

    fun nextDay() = mutate { game ->
        val request = NextDayRequest(newId(), game.currentDay)
        val audio = OperationSound(playSounds)
        val operation: suspend (String) -> Unit = { id ->
            val report = repository.nextDay(id, game.id, request)
            ensureSession(id)
            report.progression?.let { onOperationAward(id, it) }
            val current = state.value
            if (current.game?.id == report.gameId && report.completedDay > current.lastReportedDay) {
                update {
                    it.copy(
                        report = report,
                        result = report.gameResult ?: it.result,
                        latestNews = if (report.event != null) report else it.latestNews,
                        lastReportedDay = report.completedDay,
                    )
                }
                audio.confirm(report.sound())
            }
        }
        operation
    }

    fun trade(gameId: String, expectedDay: Int, assetId: String, side: TradeSide, quantity: BigDecimal): Boolean {
        val current = state.value
        val game = current.game ?: return false
        if (current.sessionId != session.value || !current.canMutate || game.status != "ACTIVE" ||
            game.id != gameId || game.currentDay != expectedDay
        ) return false
        val request = TradeRequest(newId(), gameId, assetId, side, quantity, expectedDay)
        val audio = OperationSound(playSounds)
        submit { id ->
            val execution = repository.trade(id, request)
            ensureSession(id)
            execution.progression?.let { onOperationAward(id, it) }
            audio.confirm(
                GameSound.Transaction,
                GameSound.Achievement.takeIf { execution.progression.hasNewAchievements },
            )
        }
        return true
    }

    fun invest(gameId: String, expectedDay: Int, revision: Int, offerId: String, amount: BigDecimal): Boolean {
        val current = state.value
        val game = current.game ?: return false
        if (current.sessionId != session.value || !current.canMutate || game.status != "ACTIVE" ||
            game.id != gameId || game.currentDay != expectedDay || current.revision != revision ||
            !amount.isAllowedInvestment(game.cashBalanceUsd)
        ) return false
        val request = InvestRequest(newId(), offerId, expectedDay, amount.setScale(2))
        val audio = OperationSound(playSounds)
        submit { id ->
            val receipt = repository.invest(id, gameId, request)
            ensureSession(id)
            receipt.progression?.let { onOperationAward(id, it) }
            audio.confirm(
                GameSound.Transaction,
                GameSound.Achievement.takeIf { receipt.progression.hasNewAchievements },
            )
        }
        return true
    }

    fun retryMutation() {
        val operation = pending ?: return
        submit(operation)
    }

    fun dismissReport() = update { it.copy(report = null) }

    private fun mutate(build: (Game) -> suspend (String) -> Unit) {
        val current = state.value
        val game = current.game ?: return
        if (!current.canMutate || pending != null) return
        submit(build(game))
    }

    private fun submit(operation: suspend (String) -> Unit) = runOperation { id ->
        val failure = gameFailure { operation(id) }
        ensureSession(id)
        pending = operation.takeIf { failure?.uncertain == true }
        val syncError = synchronize(id)
        onGameChanged(id)
        update {
            it.copy(
                retryPending = pending != null,
                error = listOfNotNull(failure?.message, syncError).distinct().joinToString(" ").ifEmpty { null },
            )
        }
    }

    private suspend fun synchronize(id: String): String? {
        update { it.copy(synchronized = false, portfolio = null) }
        val failure = gameFailure {
            val latest = repository.active(id)
            ensureSession(id)
            val last = state.value.game
            if (latest != null) {
                adopt(latest)
                val portfolio = repository.portfolio(id, latest.id)
                ensureSession(id)
                if (portfolio.simulationId != latest.id || portfolio.currentDay != latest.currentDay ||
                    portfolio.cashBalanceUsd.compareTo(latest.cashBalanceUsd) != 0
                ) throw GameApiException(409, "STALE_GAME_STATE")
                update { it.copy(portfolio = portfolio) }
            } else if (last != null) {
                val result = state.value.result ?: repository.result(id, last.id)
                ensureSession(id)
                update { it.copy(result = result) }
            }
        }
        update { it.copy(synchronized = failure == null, revision = it.revision + 1) }
        return failure?.message
    }

    private fun adopt(game: Game) {
        if (state.value.game?.id != game.id) {
            update { it.copy(report = null, latestNews = null, lastReportedDay = 0) }
        }
        update { it.copy(game = game, result = null, portfolio = null, synchronized = false) }
    }

    private fun runOperation(block: suspend (String) -> Unit) {
        val current = state.value
        val id = current.sessionId ?: return
        if (current.busy || session.value != id) return
        update { it.copy(busy = true, error = null) }
        job = workScope.launch {
            try {
                block(id)
            } finally {
                if (session.value == id) update { it.copy(busy = false) }
            }
        }
    }

    private fun update(transform: (GameUiState) -> GameUiState) {
        val current = state.value
        if (current.sessionId == session.value) mutableState.value = transform(current)
    }

    private suspend fun ensureSession(id: String) {
        currentCoroutineContext().ensureActive()
        if (session.value != id) throw kotlinx.coroutines.CancellationException("Game session changed")
    }

    private fun newId() = UUID.randomUUID().toString()
}

private data class Failure(val message: String, val uncertain: Boolean)

private suspend fun gameFailure(block: suspend () -> Unit): Failure? = try {
    block()
    null
} catch (failure: GameApiException) {
    Failure(failure.code ?: "The game service could not confirm the request.", failure.uncertain)
} catch (failure: AuthException) {
    Failure(
        if (failure.problem == AuthProblem.Connection) "Could not connect to the game service."
        else "The game session is unavailable.",
        failure.problem == AuthProblem.Connection || failure.problem == AuthProblem.Service,
    )
}

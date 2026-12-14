package com.am24.packmybag.trading

import com.am24.packmybag.data.network.HttpResponse
import com.am24.packmybag.data.trading.BalanceRefresh
import com.am24.packmybag.data.trading.TradeError
import com.am24.packmybag.data.trading.TradeRequest
import com.am24.packmybag.data.trading.TradeResult
import com.am24.packmybag.data.trading.TradeSide
import com.am24.packmybag.data.trading.TradeStatus
import com.am24.packmybag.data.trading.TradingApi
import com.am24.packmybag.data.trading.TradingRepository
import com.am24.packmybag.domain.AuthException
import com.am24.packmybag.domain.AuthProblem
import com.am24.packmybag.domain.CatalogAsset
import com.am24.packmybag.domain.PortfolioException
import com.am24.packmybag.domain.PortfolioProblem
import com.am24.packmybag.domain.PortfolioRepository
import com.am24.packmybag.domain.Simulation
import com.am24.packmybag.domain.SimulationException
import com.am24.packmybag.domain.SimulationProblem
import com.am24.packmybag.domain.SimulationRepository
import com.am24.packmybag.presentation.estimatedTradeAmount
import com.am24.packmybag.presentation.InvestmentState
import com.am24.packmybag.presentation.TradingViewModel
import com.am24.packmybag.presentation.PortfolioScope
import com.am24.packmybag.presentation.simulation.SimulationViewModel
import com.am24.packmybag.presentation.tradeQuantity
import java.math.BigDecimal
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TradingIntegrationTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val session = MutableStateFlow<String?>("first")
    private val asset = CatalogAsset(
        UUID.fromString("b69b101c-c53c-459d-89a6-eea3ce97a7de"),
        "STOCK", "AAPL", "Apple", "NASDAQ", "USD", "share", BigDecimal("0.000000000001"),
    )
    private val active = Simulation(
        "152e8132-222a-47ce-af29-a964a52ea791", BigDecimal("1000.00"), BigDecimal("1000.00"),
        "2026-12-04T14:00:00Z",
    )
    private val simulationBackend = FakeSimulationRepository(active)
    private val simulation = SimulationViewModel(session, simulationBackend, scope)
    private val posts = mutableListOf<Pair<String, String>>()
    private var respond: suspend (TradeRequest) -> HttpResponse = { execution(201, it) }
    private val api = TradingApi { owner, body ->
        posts += owner to body
        respond(Json.decodeFromString<TradeRequest>(body))
    }
    private val portfolioRequests = mutableListOf<String>()
    private val investments = InvestmentState(
        object : PortfolioRepository {
            override suspend fun getPortfolio(sessionId: String): Nothing {
                portfolioRequests.add(sessionId)
                throw PortfolioException(PortfolioProblem.Connection)
            }

            override suspend fun getTransactions(sessionId: String, limit: Int, offset: Int) = null
        },
        scope,
        currentOwner = { session.value?.let { PortfolioScope(it, active.id) } },
    )
    private val repository = TradingRepository(
        session, api, simulation::activeSimulation, simulation::refreshActive, scope,
        investments::tradeExecuted,
    )

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun sendsBothSidesWithExactPlainDecimalStringsAndAcceptsBothSuccessStatuses() {
        val quantity = BigDecimal("1E-12")
        repository.submit("first", asset, TradeSide.BUY, quantity)
        val buy = repository.state.value!!
        val buyResult = buy.status as TradeStatus.Executed
        assertEquals("0.000000000001", buy.request.quantity)
        assertEquals(quantity, buyResult.trade.quantity)
        assertEquals(BigDecimal("123.4567890123"), buyResult.trade.unitPriceUsd)
        assertEquals(BigDecimal("25.00"), buyResult.trade.grossAmountUsd)
        assertEquals(BigDecimal("0.00"), buyResult.trade.feeUsd)
        assertEquals("2026-12-04T15:00:00Z", buyResult.trade.executedAt)

        respond = { execution(200, it) }
        val precise = BigDecimal("1234567890123456.123456789012")
        repository.submit("first", asset, TradeSide.SELL, precise)
        val sell = repository.state.value!!
        assertEquals(TradeSide.SELL, (sell.status as TradeStatus.Executed).trade.side)
        assertEquals(precise, sell.status.trade.quantity)
        assertNotEquals(buy.request.clientRequestId, sell.request.clientRequestId)
        assertEquals(listOf("first", "first"), portfolioRequests)

        for ((posted, request) in posts.zip(listOf(buy.request, sell.request))) {
            assertEquals("first", posted.first)
            val body = Json.parseToJsonElement(posted.second).jsonObject
            assertEquals(setOf("clientRequestId", "simulationId", "assetId", "side", "quantity"), body.keys)
            assertEquals(JsonPrimitive(request.quantity), body["quantity"])
            assertEquals(JsonPrimitive(request.side.name), body["side"])
            assertEquals(JsonPrimitive(asset.id.toString()), body["assetId"])
            assertEquals(JsonPrimitive(active.id), body["simulationId"])
            assertEquals(JsonPrimitive(UUID.fromString(request.clientRequestId).toString()), body["clientRequestId"])
        }
    }

    @Test
    fun refreshesProgressionOnNewExecutionAndIdempotentReplay() {
        val progressionRefreshes = mutableListOf<String>()
        val model = TradingViewModel(simulation, api, investments,
            onTradeSuccess = { progressionRefreshes += it }, scope = scope)
        respond = { execution(201, it) }
        assertTrue(model.submit("first", asset, TradeSide.BUY, "1"))
        assertEquals(listOf("first"), progressionRefreshes)

        respond = { throw AuthException(AuthProblem.Connection) }
        assertTrue(model.submit("first", asset, TradeSide.BUY, "1"))
        assertEquals(listOf("first"), progressionRefreshes)
        respond = { execution(200, it) }
        model.retry("first")
        assertEquals(listOf("first", "first"), progressionRefreshes)
    }

    @Test
    fun validatesQuantityAndEstimatesFromPositivePrices() {
        val step = BigDecimal("0.025")
        assertEquals(BigDecimal("0.125"), tradeQuantity("0.1250", step))
        for (input in listOf("0", "-1", "+1", "1e-1", "0.01", ".125", "1.", " 1", "10000000000000000")) {
            assertNull(input, tradeQuantity(input, step))
        }
        assertNull(tradeQuantity("0.0000000000001", asset.quantityStep))
        assertNull(tradeQuantity("1", BigDecimal.ZERO))

        assertEquals(BigDecimal("15.43"), estimatedTradeAmount(BigDecimal("123.4567890123"), BigDecimal("0.125")))
        assertNull(estimatedTradeAmount(null, BigDecimal.ONE))
        assertNull(estimatedTradeAmount(BigDecimal.ZERO, BigDecimal.ONE))
    }

    @Test
    fun blocksDuplicateSubmissionAndReplaysIdenticalPayloadAfterLostResponse() {
        val gate = CompletableDeferred<Unit>()
        respond = {
            gate.await()
            throw AuthException(AuthProblem.Connection)
        }
        assertTrue(repository.submit("first", asset, TradeSide.BUY, BigDecimal("0.125")))
        assertEquals(TradeStatus.Submitting, repository.state.value?.status)
        assertFalse(repository.submit("first", asset, TradeSide.SELL, BigDecimal.ONE))
        repository.retry("first")
        assertEquals(1, posts.size)
        gate.complete(Unit)
        assertEquals(TradeStatus.Uncertain, repository.state.value?.status)
        assertTrue(portfolioRequests.isEmpty())
        assertFalse(repository.submit("first", asset, TradeSide.BUY, BigDecimal("0.125")))
        repository.dismiss("first", repository.state.value!!.request.clientRequestId)
        assertEquals(TradeStatus.Uncertain, repository.state.value?.status)

        respond = { HttpResponse(500, "Internal error") }
        repository.retry("first")
        assertEquals(TradeStatus.Uncertain, repository.state.value?.status)
        val refreshed = active.copy(cashBalanceUsd = BigDecimal("903.17"))
        simulationBackend.next = { refreshed }
        respond = { execution(200, it) }
        repository.retry("first")
        assertEquals(3, posts.size)
        assertEquals(1, posts.distinct().size)
        assertEquals(BalanceRefresh.Updated, (repository.state.value?.status as TradeStatus.Executed).balance)
        assertEquals(refreshed, simulation.activeSimulation("first"))
        assertEquals(listOf("first", "first"), simulationBackend.lookups)
        assertEquals(listOf("first"), portfolioRequests)
        assertEquals(PortfolioProblem.Connection, investments.state.value.portfolio.problem)
    }

    @Test
    fun mapsDocumentedRejectionsAndTreatsUnexpectedServerResultsAsUncertain() = runBlocking {
        val request = TradeRequest(UUID.randomUUID().toString(), active.id, asset.id.toString(), TradeSide.BUY, "1")
        for (error in TradeError.entries.filter { it != TradeError.UNKNOWN }) {
            respond = { HttpResponse(error.status, """{"error":"detail","code":"${error.name}"}""") }
            assertEquals(TradeResult.Rejected(error), api.execute("first", request))
        }
        respond = { HttpResponse(422, """{"error":"detail","code":"NEW_CODE"}""") }
        assertEquals(TradeResult.Rejected(TradeError.UNKNOWN), api.execute("first", request))
        respond = { HttpResponse(500, """{"code":"QUOTE_UNAVAILABLE"}""") }
        assertEquals(TradeResult.Uncertain, api.execute("first", request))
        respond = { HttpResponse(201, "{}") }
        assertEquals(TradeResult.Uncertain, api.execute("first", request))
        respond = { HttpResponse(422, """{"code":"INSUFFICIENT_CASH"}""") }
        repository.submit("first", asset, TradeSide.BUY, BigDecimal.ONE)
        assertEquals(TradeStatus.Rejected(TradeError.INSUFFICIENT_CASH), repository.state.value?.status)
        assertFalse(repository.state.value!!.blocksNewTrade)
        assertEquals(listOf("first"), simulationBackend.lookups)
    }

    @Test
    fun keepsExecutionAndSharedSimulationWhenBalanceRefreshFails() {
        val balance = CompletableDeferred<Simulation>()
        simulationBackend.next = { balance.await() }
        repository.submit("first", asset, TradeSide.SELL, BigDecimal.ONE)
        val execution = repository.state.value?.status as TradeStatus.Executed
        assertEquals(BalanceRefresh.Refreshing, execution.balance)
        assertFalse(repository.submit("first", asset, TradeSide.SELL, BigDecimal.ONE))
        balance.completeExceptionally(SimulationException(SimulationProblem.Connection))

        assertEquals(execution.copy(balance = BalanceRefresh.Failed), repository.state.value?.status)
        assertEquals(active, simulation.activeSimulation("first"))
        repository.retry("first")
        assertEquals(1, posts.size)
        assertEquals(listOf("first", "first"), simulationBackend.lookups)
    }

    @Test
    fun clearsUncertainTradeOnLogoutAndNeverReplaysItForAnotherSession() {
        respond = { HttpResponse(500, "") }
        repository.submit("first", asset, TradeSide.BUY, BigDecimal.ONE)
        val previous = repository.state.value!!.request
        session.value = null
        assertNull(repository.state.value)
        session.value = "second"
        repository.retry("first")
        repository.retry("second")
        assertFalse(repository.submit("first", asset, TradeSide.BUY, BigDecimal.ONE))
        assertEquals(1, posts.size)
        respond = { execution(201, it) }
        repository.submit("second", asset, TradeSide.BUY, BigDecimal.ONE)
        assertEquals("second", posts.last().first)
        assertNotEquals(previous.clientRequestId, repository.state.value!!.request.clientRequestId)
    }

    private fun execution(status: Int, request: TradeRequest) = HttpResponse(
        status, """
        {"transactionId":"f07e8b64-1178-48ff-ad1a-8b06f6d1fb3d","clientRequestId":"${request.clientRequestId}",
         "simulationId":"${request.simulationId}","assetId":"${request.assetId}","side":"${request.side.name}",
         "quantity":"${request.quantity.toBigDecimal().setScale(12).toPlainString()}","unitPriceUsd":"123.4567890123",
         "grossAmountUsd":"25.00","feeUsd":"0.00","executedAt":"2026-12-04T15:00:00Z"}
        """.trimIndent(),
    )

    private class FakeSimulationRepository(active: Simulation) : SimulationRepository {
        var next: suspend () -> Simulation = { active }
        val lookups = mutableListOf<String>()

        override suspend fun getActive(sessionId: String): Simulation {
            lookups += sessionId
            return next()
        }

        override suspend fun create(sessionId: String, amount: BigDecimal): Simulation =
            error("Unexpected simulation creation")
    }
}

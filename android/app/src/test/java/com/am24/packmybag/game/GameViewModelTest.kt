package com.am24.packmybag.game

import com.am24.packmybag.R
import com.am24.packmybag.audio.GameSound
import com.am24.packmybag.data.game.GameRepository
import com.am24.packmybag.data.game.ProgressionAward
import com.am24.packmybag.data.game.TradeSide
import com.am24.packmybag.data.network.HttpResponse
import com.am24.packmybag.domain.AuthException
import com.am24.packmybag.domain.AuthProblem
import com.am24.packmybag.presentation.game.GameViewModel
import com.am24.packmybag.presentation.game.outcomeLabel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class GameViewModelTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val session = MutableStateFlow<String?>(null)
    private var day: Int? = 1
    private var gameId = "game"
    private var cash = "0.00"
    private var lockedCapital = "0.00"
    private val requests = mutableListOf<String>()
    private val awards = mutableListOf<ProgressionAward>()
    private val sounds = mutableListOf<List<GameSound>>()
    private var onNext: suspend (String) -> HttpResponse = { error("Unexpected Next Day") }
    private var onCreate: suspend () -> HttpResponse = { error("Unexpected create") }
    private var onTrade: suspend (String) -> HttpResponse = { error("Unexpected trade") }
    private var onInvest: suspend (String) -> HttpResponse = { error("Unexpected investment") }
    private var onResult: () -> HttpResponse = { HttpResponse(200, resultJson) }
    private var onPortfolio: () -> HttpResponse = { HttpResponse(200, portfolioJson(requireNotNull(day))) }
    private val model = GameViewModel(session, GameRepository { _, method, path, body ->
        requests += "$method $path"
        when (path) {
            "games/active" -> day?.let { HttpResponse(200, activeGame(it)) }
                ?: HttpResponse(404, """{"error":"Active game not found"}""")
            "games" -> { assertNull(body); onCreate() }
            "games/$gameId/next-day" -> onNext(requireNotNull(body))
            "games/$gameId/ventures/invest" -> onInvest(requireNotNull(body))
            "games/$gameId/result" -> onResult()
            "portfolio?simulationId=$gameId" -> onPortfolio()
            "trades" -> onTrade(requireNotNull(body))
            else -> error("Unexpected path $path")
        }
    }, scope = scope, onOperationAward = { _, award -> awards += award }, playSounds = { sounds += it })
    private val state get() = model.state.value

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun uncertainNextDayKeepsOriginalRequestAfterServerDayAdvances() {
        session.value = "account"
        val release = CompletableDeferred<Unit>()
        val posted = mutableListOf<String>()
        onNext = { body ->
            posted += body
            if (posted.size == 1) {
                release.await()
                day = 2
                throw AuthException(AuthProblem.Connection)
            }
            HttpResponse(200, report(body, extraFields = ""","equityChangeUsd":"25.00""""))
        }

        model.nextDay()
        model.nextDay()
        assertTrue(state.busy)
        assertEquals(1, posted.size)
        release.complete(Unit)
        assertTrue(state.retryPending)
        assertEquals(2, state.game?.currentDay)
        assertNull(state.report)
        assertTrue(sounds.isEmpty())

        val revision = state.revision
        model.nextDay()
        assertEquals(1, posted.size)
        model.retryMutation()
        assertEquals(listOf(posted.first(), posted.first()), posted)
        assertEquals(1, state.report?.completedDay)
        assertEquals(2, state.game?.currentDay)
        assertEquals(2, state.portfolio?.currentDay)
        assertFalse(state.retryPending)
        assertTrue(state.revision > revision)
        assertFalse(state.canMutate)
        model.dismissReport()
        model.retryMutation()
        assertNull(state.report)
        assertTrue(state.canMutate)
        assertEquals(2, posted.size)
        model.refresh()
        assertEquals(listOf(listOf(GameSound.Positive)), sounds)
    }

    @Test
    fun staleDayReloadsActiveGameAndNextAttemptUsesNewDayAndId() {
        session.value = "account"
        val posted = mutableListOf<String>()
        onNext = { body ->
            posted += body
            if (posted.size == 1) {
                day = 3
                HttpResponse(409, """{"error":"STALE_DAY"}""")
            } else {
                day = 4
                HttpResponse(200, report(body))
            }
        }

        model.nextDay()
        assertEquals(3, state.game?.currentDay)
        assertEquals(3, state.portfolio?.currentDay)
        assertEquals("STALE_DAY", state.error)
        assertFalse(state.retryPending)
        model.nextDay()
        assertEquals(3, field(posted[1], "expectedDay").int)
        assertNotEquals(field(posted[0], "clientRequestId"), field(posted[1], "clientRequestId"))
        assertEquals(4, state.game?.currentDay)
    }

    @Test
    fun tradeCompletionLoadsResultAndNewGameClearsOldState() {
        session.value = "account"
        onTrade = { body ->
            assertEquals("0.000001", field(body, "quantity").content)
            assertTrue(field(body, "quantity").isString)
            assertEquals("game", field(body, "simulationId").content)
            assertEquals(1, field(body, "expectedDay").int)
            val id = field(body, "clientRequestId").content
            day = null
            HttpResponse(201, """{
                "transactionId":"trade","clientRequestId":"$id","simulationId":"game",
                "assetId":"asset","side":"SELL","quantity":"0.000001","unitPriceUsd":"0.01",
                "grossAmountUsd":"0.00","feeUsd":"0.00","gameDay":1,"realizedPnlUsd":"0.00",
                "executedAt":"2026-12-15T10:00:00Z"
            }""")
        }

        assertTrue(model.trade("game", 1, "asset", TradeSide.SELL, "0.000001".toBigDecimal()))
        assertEquals("LOST", state.result?.status)
        assertTrue("GET games/game/result" in requests)
        assertFalse(state.canMutate)
        assertTrue(state.canStart)
        val result = requireNotNull(state.result)
        assertEquals(R.string.game_result_early_defeat, result.outcomeLabel(60))
        assertEquals(R.string.game_result_early_defeat, result.copy(completedDays = 59).outcomeLabel(60))
        assertEquals(R.string.game_result_defeat, result.copy(completedDays = 60).outcomeLabel(60))
        assertEquals(R.string.game_result_victory, result.copy(status = "WON", completedDays = 60).outcomeLabel(60))
        assertNull(state.error)

        onCreate = {
            gameId = "new-game"
            day = 1
            HttpResponse(201, activeGame(1))
        }
        model.create()
        assertEquals("new-game", state.game?.id)
        assertNull(state.result)
        assertNull(state.report)
        assertNull(state.latestNews)
        assertEquals(0, state.lastReportedDay)
    }

    @Test
    fun creationForwardsTheAwardFromThePostResponse() {
        day = null
        session.value = "account"
        onCreate = {
            day = 1
            HttpResponse(201, activeGame(1).dropLast(1) + ""","progression":$awardJson}""")
        }
        model.create()
        assertEquals("NEW_BEGINNING", awards.single().newlyUnlockedAchievements.single().code)
        assertTrue(state.canMutate)
    }

    @Test
    fun completedGameRemainsReadOnlyWhenTheResultNeedsAnotherFetch() {
        session.value = "account"
        day = null
        onResult = { HttpResponse(503, """{"error":"RESULT_UNAVAILABLE"}""") }
        model.refresh()
        assertEquals("RESULT_UNAVAILABLE", state.error)
        assertFalse(state.canMutate)
        assertFalse(state.canStart)

        onResult = { HttpResponse(200, resultJson) }
        model.refresh()
        assertTrue(state.showResult)
        assertNull(state.error)
        assertFalse(state.canMutate)
        assertTrue(state.canStart)
    }

    @Test
    fun uncertainTradeBlocksDuplicatesAndReplaysOriginalOrderAfterDayChanges() {
        session.value = "account"
        val release = CompletableDeferred<Unit>()
        val posted = mutableListOf<String>()
        onTrade = { body ->
            posted += body
            if (posted.size == 1) {
                release.await()
                day = 2
                throw AuthException(AuthProblem.Connection)
            }
            val request = field(body, "clientRequestId").content
            HttpResponse(200, """{
                "transactionId":"trade","clientRequestId":"$request","simulationId":"game",
                "assetId":"asset","side":"BUY","quantity":"1.000000","unitPriceUsd":"1.00",
                "grossAmountUsd":"1.00","feeUsd":"0.00","gameDay":1,"realizedPnlUsd":null,
                "executedAt":"2026-12-15T10:00:00Z","progression":{
                    "newlyUnlockedAchievements":[],"gainedXp":1,"previousLevel":1,"level":1,"totalXp":1
                }
            }""")
        }

        assertTrue(model.trade("game", 1, "asset", TradeSide.BUY, "1.000000".toBigDecimal()))
        assertFalse(model.trade("game", 1, "asset", TradeSide.BUY, "1.000000".toBigDecimal()))
        release.complete(Unit)
        assertTrue(state.retryPending)
        assertEquals(2, state.game?.currentDay)
        val revision = state.revision
        model.retryMutation()
        assertEquals(listOf(posted.first(), posted.first()), posted)
        assertEquals(1, awards.single().gainedXp)
        assertEquals(listOf(listOf(GameSound.Transaction)), sounds)
        assertEquals(2, state.portfolio?.currentDay)
        assertTrue(state.revision > revision)
        assertFalse(state.retryPending)
        assertFalse(model.trade("game", 1, "asset", TradeSide.BUY, "1.000000".toBigDecimal()))
    }

    @Test
    fun rejectedStaleTradeReloadsDayAndRequiresNewOrder() {
        session.value = "account"
        onTrade = {
            day = 2
            HttpResponse(409, """{"code":"STALE_DAY"}""")
        }
        assertTrue(model.trade("game", 1, "asset", TradeSide.BUY, "1.000000".toBigDecimal()))
        assertEquals("STALE_DAY", state.error)
        assertEquals(2, state.game?.currentDay)
        assertFalse(state.retryPending)
        model.retryMutation()
        assertEquals(1, requests.count { it == "POST trades" })
        assertTrue(sounds.isEmpty())
    }

    @Test
    fun uncertainInvestmentReplaysOriginalOrderAndForwardsConfirmedAward() {
        day = 13
        cash = "1000.00"
        session.value = "account"
        val posted = mutableListOf<String>()
        val release = CompletableDeferred<Unit>()
        onInvest = { body ->
            posted += body
            if (posted.size == 1) {
                release.await()
                day = 14
                cash = "750.00"
                lockedCapital = "250.00"
                throw AuthException(AuthProblem.Connection)
            }
            val request = field(body, "clientRequestId").content
            HttpResponse(200, """{
                "investmentId":"investment","clientRequestId":"$request","offerId":"offer",
                "templateCode":"CLOUDNEST","name":"CloudNest","category":"ESTABLISHED",
                "investedDay":13,"maturityDay":17,"amountUsd":"250.00","progression":{
                    "newlyUnlockedAchievements":[{
                        "code":"VENTURE_CAPITALIST","name":"Venture Capitalist","description":"Invest in a startup",
                        "xpReward":20,"iconKey":"venture","unlockedColor":null,"unlockedAt":"2026-12-15T10:00:00Z"
                    }],
                    "gainedXp":20,"previousLevel":1,"level":1,"totalXp":20
                }
            }""")
        }

        val revision = state.revision
        assertTrue(model.invest("game", 13, revision, "offer", "250".toBigDecimal()))
        assertFalse(model.invest("game", 13, revision, "offer", "250".toBigDecimal()))
        release.complete(Unit)
        assertTrue(state.retryPending)
        assertEquals(14, state.game?.currentDay)
        assertTrue(awards.isEmpty())
        assertTrue(sounds.isEmpty())

        model.retryMutation()
        assertEquals(listOf(posted.first(), posted.first()), posted)
        assertEquals(13, field(posted.first(), "expectedDay").int)
        assertEquals("250.00", field(posted.first(), "amountUsd").content)
        assertEquals("VENTURE_CAPITALIST", awards.single().newlyUnlockedAchievements.single().code)
        assertEquals(listOf(listOf(GameSound.Transaction, GameSound.Achievement)), sounds)
        assertEquals(14, state.portfolio?.currentDay)
        assertEquals("250.00".toBigDecimal(), state.portfolio?.lockedCapitalUsd)
        assertTrue(state.revision > revision)
        assertFalse(state.retryPending)
    }

    @Test
    fun staleInvestmentRefreshesWithoutReplayingRejectedOrder() {
        day = 13
        cash = "1000.00"
        session.value = "account"
        val oldRevision = state.revision
        onInvest = {
            day = 14
            HttpResponse(409, """{"error":"STALE_DAY"}""")
        }

        assertTrue(model.invest("game", 13, oldRevision, "offer", "100".toBigDecimal()))
        assertEquals("STALE_DAY", state.error)
        assertEquals(14, state.portfolio?.currentDay)
        assertFalse(state.retryPending)
        assertFalse(model.invest("game", 13, state.revision, "offer", "100".toBigDecimal()))
        assertFalse(model.invest("game", 14, oldRevision, "offer", "100".toBigDecimal()))
        model.retryMutation()
        assertEquals(1, requests.count { it == "POST games/game/ventures/invest" })
    }

    @Test
    fun uncertainCreationLooksUpExistingGameBeforeAllowingAnotherPost() {
        day = null
        session.value = "account"
        assertTrue(state.synchronized)
        assertNull(state.game)
        onCreate = {
            day = 1
            throw AuthException(AuthProblem.Connection)
        }

        model.create()
        model.create()
        assertEquals("game", state.game?.id)
        assertEquals(
            listOf("GET games/active", "POST games", "GET games/active", "GET portfolio?simulationId=game"),
            requests,
        )
    }

    @Test
    fun inconsistentPortfolioIsHiddenUntilRefreshSucceeds() {
        onPortfolio = { HttpResponse(200, portfolioJson(2)) }
        session.value = "account"
        assertNull(state.portfolio)
        assertEquals("STALE_GAME_STATE", state.error)
        assertFalse(state.canMutate)
        model.nextDay()

        day = 2
        model.refresh()
        assertEquals(2, state.portfolio?.currentDay)
        assertTrue(state.canMutate)
        assertNull(state.error)
    }

    @Test
    fun latestNewsSurvivesReportDismissalAndDaysWithoutEvents() {
        session.value = "account"
        onNext = { body ->
            val completed = requireNotNull(day)
            day = completed + 1
            val event = if (completed == 1) ""","event":{
                "eventType":"ECONOMIC_BOOM","targetTicker":null,"targetSector":null,
                "effectRate":"0.05","cashLossUsd":null
            }""" else ""
            HttpResponse(200, report(body, event))
        }
        model.nextDay()
        model.dismissReport()
        model.nextDay()

        assertEquals(2, state.report?.completedDay)
        assertEquals(1, state.latestNews?.completedDay)
        assertEquals("ECONOMIC_BOOM", state.latestNews?.event?.eventType)
        session.value = null
        assertNull(state.latestNews)
    }

    @Test
    fun finalReportMustBeAcknowledgedBeforeShowingResult() {
        session.value = "account"
        onNext = { body ->
            day = null
            HttpResponse(200, report(body, ""","gameResult":$resultJson,"progression":$awardJson""", currentDay = 1))
        }
        model.nextDay()
        assertEquals("LOST", state.result?.status)
        assertEquals(1, state.report?.completedDay)
        assertFalse(state.showResult)
        assertFalse(state.canMutate)
        assertFalse(state.canStart)
        assertFalse("GET games/game/result" in requests)
        assertEquals(20, awards.single().gainedXp)

        model.dismissReport()
        assertTrue(state.showResult)
        assertTrue(state.canStart)
        assertNull(state.report)
    }

    @Test
    fun logoutDropsPendingOperationAndReport() {
        session.value = "account"
        onNext = { HttpResponse(503, "") }
        model.nextDay()
        assertTrue(state.retryPending)

        session.value = null
        assertNull(state.game)
        assertNull(state.report)
        assertFalse(state.retryPending)
        model.retryMutation()
        assertEquals(1, requests.count { it == "POST games/game/next-day" })
    }

    private fun activeGame(day: Int) = """{
        "id":"$gameId","initialCashUsd":"10000.00","cashBalanceUsd":"$cash","status":"ACTIVE",
        "currentDay":$day,"maxDays":60,"difficulty":"BEGINNER","targetEquityUsd":"20000.00","marketTrend":"BULL"
    }"""

    private fun portfolioJson(day: Int) = """{
        "simulationId":"$gameId","currentDay":$day,"initialCashUsd":"10000.00","cashBalanceUsd":"$cash",
        "holdingsValueUsd":"9000.00","costBasisUsd":"10000.00","unrealizedPnlUsd":"-1000.00",
        "realizedPnlUsd":"0.00","lockedCapitalUsd":"$lockedCapital","equityUsd":"9000.00",
        "totalPnlUsd":"-1000.00","totalPnlPct":"-10.00","holdings":[]
    }"""

    private fun report(body: String, extraFields: String = "", currentDay: Int? = null): String {
        val id = field(body, "clientRequestId").content
        val previous = field(body, "expectedDay").int
        return """{
            "gameId":"$gameId","clientRequestId":"$id","completedDay":$previous,"currentDay":${currentDay ?: previous + 1},
            "completedDifficulty":"BEGINNER","marketTrend":"BULL"$extraFields
        }"""
    }

    private fun field(body: String, field: String) = Json.parseToJsonElement(body).jsonObject.getValue(field).jsonPrimitive

    private val resultJson = """{
        "status":"LOST","initialCapitalUsd":"10000.00","finalEquityUsd":"100.00","targetEquityUsd":"20000.00",
        "totalPnlUsd":"-9900.00","returnPercent":"-99.00","completedDays":0,"tradeCount":1,"completionXp":0
    }"""

    private val awardJson = """{
        "newlyUnlockedAchievements":[{
            "code":"NEW_BEGINNING","name":"New Beginning","description":"Start your first game.",
            "xpReward":20,"iconKey":"achievement_account_opened","unlockedColor":null,
            "unlockedAt":"2026-12-15T10:00:00Z"
        }],"gainedXp":20,"previousLevel":1,"level":1,"totalXp":20
    }"""
}

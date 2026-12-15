package com.am24.simulation

import com.am24.game.events.RandomEventEngine
import com.am24.game.config.EventTemplate
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import com.am24.portfolio.ClosingEquity
import com.am24.progression.*
import com.am24.game.config.MarketTrend
import com.am24.game.config.RiskLevel
import com.am24.game.market.*
import com.am24.game.config.Sector
import com.am24.game.config.StartupTemplate
import com.am24.ventures.*
import java.math.BigDecimal
import java.util.UUID
import kotlin.test.*

class NextDayTest {
    private val owner = UUID.randomUUID()
    private val game = UUID.randomUUID()
    private val key = UUID.randomUUID()
    private val trend = Trend(BigDecimal("0.01"), 2)
    private var run = LockedSimulation(owner, true, BigDecimal("10.00"), 12, 23L, GlobalTrend(MarketTrend.BULL, trend))
    private var state = MarketState(run.global, mapOf("ABC" to AssetState(BigDecimal.TEN, RiskLevel.LOW, trend, Sector.TECHNOLOGY)))
    private var equity = BigDecimal("101.00")
    private var saved: DailyReport? = null
    private val closes = mutableListOf<DayClose>()
    private val ledger = mutableListOf<Offer>()
    private val unlocked = mutableSetOf<AchievementCode>()
    private var xp = 0
    private val engine = AchievementEngine { candidates, bonus ->
        progressionAward(xp, candidates.filter(unlocked::add).map {
            Achievement(it.name, it.name, "", if (it == AchievementCode.FIRST_VICTORY) 100 else 50,
                "", null, java.time.Instant.EPOCH)
        }, bonus).also { xp = it.totalXp }
    }
    private val tx = object : DayTransaction {
        override val ventures = object : VentureStore {
            override fun offers() = ledger.toList()
            override fun publish(template: StartupTemplate, day: Int) {
                ledger.add(Offer(UUID.randomUUID(), template, day, day + 2))
            }
            override fun complete(investment: Investment) {
                val index = ledger.indexOfFirst { it.id == investment.order.offer }
                ledger[index] = ledger[index].copy(investment = investment)
            }
        }
        override fun lock() = run
        override fun report(request: UUID) = saved?.takeIf { it.clientRequestId == request.toString() }
        override fun market(run: LockedSimulation) = state
        override fun closeMarket(close: DayClose, run: LockedSimulation): ClosingEquity {
            closes.add(close)
            state = close.market
            return ClosingEquity(equity, BigDecimal("-1.00"))
        }
        override fun finish(run: LockedSimulation, status: FinalStatus, equity: BigDecimal): GameResult {
            this@NextDayTest.run = run.copy(active = false)
            return GameResult(status.name, "10000.00", equity.toPlainString(), "20000.00",
                (equity - BigDecimal("10000.00")).toPlainString(), "0.00", run.day, 0, completionXp(status, run.day, true))
        }
        override fun award(run: LockedSimulation, equity: BigDecimal, successfulVenture: Boolean,
                           status: FinalStatus?, completionXp: Int) =
            engine.dayClosed(run.day, equity, successfulVenture, status, completionXp)

        override fun save(report: DailyReport) {
            run = run.copy(day = report.currentDay)
            saved = report
        }
    }

    private fun reject(code: String, day: Int, user: UUID = owner, request: UUID = key) {
        val before = Triple(run, state, saved)
        assertEquals(code, assertFailsWith<GameError> { tx.advance(user, game, request, day) }.code)
        assertEquals(before, Triple(run, state, saved))
    }

    @Test fun publishesOnEntryAndReplaysWithoutGeneratingAgain() {
        val report = tx.advance(owner, game, key, 12)
        assertEquals(13, ledger.single().from)
        assertNotNull(overview(run, ledger).offer)
        assertEquals(report, tx.advance(owner, game, key, 12))
        assertEquals(1, ledger.size)
    }

    @Test fun expensesPrecedePayoutAndSnapshotAndReplayIsInert() {
        selectEvent(EventTemplate.UNEXPECTED_EXPENSES)
        val id = UUID.randomUUID()
        val order = Order(UUID.randomUUID(), id, 45, BigDecimal("200.00"))
        val offer = Offer(id, StartupTemplate.CLOUD_NEST, 43, 45, Investment(UUID.randomUUID(), order, 49))
        ledger.add(offer)
        // Pick an expense day with a nonzero payout.
        val seed = (0L..5000L).first {
            RandomEventEngine.generate(it, 49, state, run.cashBalanceUsd)?.type == EventTemplate.UNEXPECTED_EXPENSES &&
                offer.resolve(it, 49)!!.result!!.payout.signum() > 0
        }
        run = run.copy(seed = seed)
        val first = tx.advance(owner, game, key, 49)
        assertEquals("10.00", first.event?.cashLossUsd)
        assertEquals(first.startupOutcomes.single().payoutUsd, closes.single().cash.toPlainString())
        assertEquals(first.startupOutcomes, overview(run, ledger).completed)
        assertNull(ledger.single().resolve(seed, 49))
        saved = Json.decodeFromString<DailyReport>(Json.encodeToString(first))
        assertEquals(first, tx.advance(owner, game, key, 49))
        assertEquals(1, closes.size)
    }

    @Test fun completedDayControlsDifficultyAndPrices() {
        val expected = MarketSimulationEngine.resolve(run.seed, 12, state)
        val report = tx.advance(owner, game, key, 12)
        assertEquals(expected, state)
        assertEquals(13, run.day)
        assertEquals("101.00", report.equityUsd)
        assertEquals("-1.00", report.equityChangeUsd)
        assertEquals("BEGINNER", report.completedDifficulty)
        assertEquals("INVESTOR", report.currentDifficulty)
        assertEquals(true, report.difficultyChanged)
        assertEquals("INVESTOR", tx.advance(owner, game, UUID.randomUUID(), 13).completedDifficulty)
    }

    @Test fun ownershipPrecedesReplayAndReplayPrecedesStatus() {
        val first = tx.advance(owner, game, key, 12)
        reject("STALE_DAY", 12, request = UUID.randomUUID())
        reject("REQUEST_ID_REUSED", 13)
        run = run.copy(active = false)
        reject("GAME_NOT_FOUND", 12, UUID.randomUUID())
        reject("GAME_INACTIVE", 13, request = UUID.randomUUID())
        assertSame(first, tx.advance(owner, game, key, 12))
    }

    @Test fun transitionsFollowEachCompletedStage() {
        for (day in listOf(12, 24, 36, 48)) {
            run = run.copy(day = day)
            val transition = tx.advance(owner, game, UUID.randomUUID(), day)
            assertEquals(true, transition.difficultyChanged)
            val next = tx.advance(owner, game, UUID.randomUUID(), day + 1)
            assertEquals(transition.currentDifficulty, next.completedDifficulty)
            assertEquals(false, next.difficultyChanged)
        }
    }

    private fun selectEvent(type: EventTemplate) {
        val seed = (0L..5000L).first {
            RandomEventEngine.generate(it, 49, state, run.cashBalanceUsd)?.type == type
        }
        run = run.copy(day = 49, seed = seed)
    }

    @Test fun expensesAreAppliedBeforeSnapshotAndReplayDoesNotChargeAgain() {
        selectEvent(EventTemplate.UNEXPECTED_EXPENSES)
        val first = tx.advance(owner, game, key, 49)
        assertEquals(0, closes.single().cash.signum())
        assertEquals("UNEXPECTED_EXPENSES", first.event?.eventType)
        assertEquals("10.00", first.event?.cashLossUsd)
        val json = Json.encodeToString(first)
        assertFalse("seed" in json || "trendDays" in json || "trendRate" in json)
        saved = Json.decodeFromString<DailyReport>(json)
        assertEquals(first, tx.advance(owner, game, key, 49))
        assertEquals(1, closes.size)
    }

    @Test fun reportRateIsUsedInClosingPriceAndEarlierReportsStillDecode() {
        selectEvent(EventTemplate.CORPORATE_SCANDAL)
        val before = state
        val report = tx.advance(owner, game, key, 49)
        val event = assertNotNull(report.event)
        assertEquals("ABC", event.targetTicker)
        assertEquals("CORPORATE_SCANDAL", event.eventType)
        val modifiers = mapOf("ABC" to assertNotNull(event.effectRate).toBigDecimal())
        assertEquals(MarketSimulationEngine.resolve(run.seed, 49, before, modifiers), state)
        assertEquals(run.cashBalanceUsd, closes.single().cash)
        val legacy = Json.decodeFromString<DailyReport>("""{
            "gameId":"$game","clientRequestId":"$key","completedDay":49,
            "currentDay":50,"completedDifficulty":"SURVIVOR","marketTrend":"BULL"
        }""")
        assertNull(legacy.event)
        saved = legacy
        assertSame(legacy, tx.advance(owner, game, key, 49))
        assertEquals(1, closes.size)
    }

    @Test fun bankruptcyBypassesLimitsAndIsPermanent() {
        selectEvent(EventTemplate.BANKRUPTCY)
        val report = tx.advance(owner, game, key, 49)
        assertEquals("ABC", report.event?.targetTicker)
        assertEquals("-1.00000000", report.event?.effectRate)
        val dead = state.assets.getValue("ABC")
        assertEquals(AssetStatus.BANKRUPT, dead.status)
        assertEquals(BigDecimal("0.00"), dead.price)
        tx.advance(owner, game, UUID.randomUUID(), 50)
        assertEquals(dead, state.assets.getValue("ABC"))
    }

    @Test fun daySixtyFinishesAndReplaysWithoutEnteringDaySixtyOne() {
        run = run.copy(day = 59)
        equity = BigDecimal("20000.00")
        val penultimate = tx.advance(owner, game, key, 59)
        assertEquals(60, penultimate.currentDay)
        assertNull(penultimate.gameResult)
        val finalKey = UUID.randomUUID()
        val final = tx.advance(owner, game, finalKey, 60)
        assertEquals(60, final.currentDay)
        assertEquals(60, final.completedDay)
        assertEquals("WON", final.gameResult?.status)
        assertEquals(100, final.gameResult?.completionXp)
        assertEquals(250, final.progression?.gainedXp)
        reject("GAME_INACTIVE", 60, request = UUID.randomUUID())
        assertEquals(final, tx.advance(owner, game, finalKey, 60))
        assertEquals(2, closes.size)
    }

    @Test fun milestonesAreAwardedOnEntryAndReplayPreservesTheOriginalAward() {
        equity = BigDecimal("10000.00")
        for ((day, code) in listOf(24 to AchievementCode.TRADER, 48 to AchievementCode.SURVIVOR)) {
            run = run.copy(day = day)
            val request = UUID.randomUUID()
            val report = tx.advance(owner, game, request, day)
            assertEquals(day + 1, report.currentDay)
            assertEquals(listOf(code.name), report.progression?.newlyUnlockedAchievements?.map { it.code })
            assertEquals(report, tx.advance(owner, game, request, day))
        }
        assertEquals(2, closes.size)
    }

    @Test fun closingDaySixtyWithDefeatRecordsTheBonusOnce() {
        run = run.copy(day = 60)
        equity = BigDecimal("10000.00")
        val report = tx.advance(owner, game, key, 60)
        assertEquals("LOST", report.gameResult?.status)
        assertEquals(30, report.gameResult?.completionXp)
        assertEquals(80, report.progression?.gainedXp)
        assertEquals(report, tx.advance(owner, game, key, 60))
        assertEquals(80, xp)
        assertEquals(1, closes.size)
    }

    @Test fun earlyDefeatKeepsCurrentDayAndOutstandingInvestment() {
        equity = BigDecimal("100.00")
        val id = UUID.randomUUID()
        val investment = Investment(UUID.randomUUID(), Order(UUID.randomUUID(), id, 10, equity), 14)
        ledger.add(Offer(id, StartupTemplate.CLOUD_NEST, 10, 12, investment))
        val report = tx.advance(owner, game, key, 12)
        assertEquals(12, report.currentDay)
        assertEquals("LOST", report.gameResult?.status)
        assertEquals(0, report.gameResult?.completionXp)
        assertEquals(listOf(investment), ledger.map { it.investment })
        reject("GAME_INACTIVE", 12, request = UUID.randomUUID())
        assertEquals(report, tx.advance(owner, game, key, 12))
        assertEquals(1, closes.size)
    }

    @Test fun resultThresholdsDependOnWhetherDaySixtyWasResolved() {
        fun evaluate(day: Int, amount: String, resolved: Boolean = true) =
            evaluateGameResult(day, BigDecimal(amount), resolved)
        assertEquals(FinalStatus.WON, evaluate(60, "20000.00"))
        assertEquals(FinalStatus.LOST, evaluate(60, "19999.99"))
        assertEquals(FinalStatus.LOST, evaluate(59, "100.00"))
        assertEquals(FinalStatus.LOST, evaluate(60, "99.99", false))
        assertNull(evaluate(59, "100.01"))
        assertNull(evaluate(59, "20000.00"))
        assertNull(evaluate(60, "20000.00", false))
    }
}

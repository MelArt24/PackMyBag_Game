package com.am24.packmybag.game

import com.am24.packmybag.data.game.GameApiException
import com.am24.packmybag.data.game.GameRepository
import com.am24.packmybag.data.game.InvestRequest
import com.am24.packmybag.data.network.HttpResponse
import java.math.BigDecimal
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class GameRepositoryTest {
    @Test
    fun gameReadsUseRunScopedPathsAndPreserveDecimalPrecision() = runBlocking {
        val data = GameRepository { session, method, path, body ->
            assertEquals("account", session)
            assertEquals("GET", method)
            assertNull(body)
            HttpResponse(200, when (path) {
                "games/run/market" -> """[{
                    "assetId":"asset","ticker":"NEXA","name":"Nexa Systems","description":"Software",
                    "sector":"TECHNOLOGY","riskLevel":"LOW","status":"BANKRUPT",
                    "priceUsd":"0.00","changeUsd":"0.00","changePct":null
                }]"""
                "games/run/market/asset/history" -> """[{"day":0,"priceUsd":"150.00"},{"day":1,"priceUsd":"0.00"}]"""
                "portfolio?simulationId=run" -> """{
                    "simulationId":"run","initialCashUsd":"10000.00","cashBalanceUsd":"9750.00","currentDay":13,
                    "holdingsValueUsd":"0.00","costBasisUsd":"0.00","unrealizedPnlUsd":"0.00",
                    "realizedPnlUsd":"0.00","lockedCapitalUsd":"250.00","equityUsd":"10000.00",
                    "totalPnlUsd":"0.00","totalPnlPct":"0.00","holdings":[]
                }"""
                "portfolio/history?simulationId=run" -> """{"simulationId":"run","points":[{
                    "gameDay":0,"cashBalanceUsd":"10000.00","holdingsValueUsd":"0.00",
                    "lockedCapitalUsd":"0.00","equityUsd":"10000.00"
                }]}"""
                "transactions?simulationId=run&limit=10&offset=20" -> """{
                    "simulationId":"run","limit":10,"offset":20,"transactions":[{
                        "transactionId":"trade","clientRequestId":"request","simulationId":"run",
                        "assetId":"asset","ticker":"NEXA","name":"Nexa Systems","side":"SELL","quantity":"0.123456",
                        "unitPriceUsd":"123.45","grossAmountUsd":"15.24","feeUsd":"0.04","gameDay":8,
                        "realizedPnlUsd":"-0.01","executedAt":"2026-12-15T10:00:00Z"
                    }]
                }"""
                "games/run/ventures" -> """{
                    "currentDay":13,"cashBalanceUsd":"9750.00","categories":[],"offer":null,
                    "active":[],"completed":[]
                }"""
                else -> error("Unexpected path $path")
            })
        }

        assertEquals(BigDecimal("0.00"), data.market("account", "run").single().priceUsd)
        assertNull(data.market("account", "run").single().changePct)
        assertEquals(0, data.priceHistory("account", "run", "asset").first().day)
        assertEquals(BigDecimal("250.00"), data.portfolio("account", "run").lockedCapitalUsd)
        assertEquals(0, data.portfolioHistory("account", "run").points.single().gameDay)
        val trade = data.transactions("account", "run", 10, 20).transactions.single()
        assertEquals(BigDecimal("0.123456"), trade.quantity)
        assertEquals(BigDecimal("-0.01"), trade.realizedPnlUsd)
        assertEquals(8, trade.gameDay)
        assertNull(data.ventures("account", "run").offer)
    }

    @Test
    fun investUsesIntegerDayAndDecimalStringAndDecodesProgression() = runBlocking {
        val data = GameRepository { _, method, path, body ->
            assertEquals("POST", method)
            assertEquals("games/run/ventures/invest", path)
            val json = Json.parseToJsonElement(requireNotNull(body)).jsonObject
            assertEquals(setOf("clientRequestId", "offerId", "expectedDay", "amountUsd"), json.keys)
            assertEquals(13, json.getValue("expectedDay").jsonPrimitive.int)
            assertFalse(json.getValue("expectedDay").jsonPrimitive.isString)
            assertEquals("250.00", json.getValue("amountUsd").jsonPrimitive.content)
            assertTrue(json.getValue("amountUsd").jsonPrimitive.isString)
            HttpResponse(200, """{
                "investmentId":"investment","clientRequestId":"request","offerId":"offer",
                "templateCode":"CLOUD","name":"CloudNest","category":"ESTABLISHED",
                "investedDay":13,"maturityDay":18,"amountUsd":"250.00",
                "progression":{"newlyUnlockedAchievements":[],"gainedXp":10,"previousLevel":1,"level":1,"totalXp":10}
            }""")
        }

        val receipt = data.invest("account", "run", InvestRequest("request", "offer", 13, BigDecimal("250.00")))
        assertEquals(18, receipt.maturityDay)
        assertEquals(10, receipt.progression?.gainedXp)
    }

    @Test
    fun unrelated404DoesNotOpenStartGame() = runBlocking {
        val data = GameRepository { _, _, _, _ -> HttpResponse(404, """{"error":"Not Found"}""") }
        val failure = runCatching { data.active("account") }.exceptionOrNull()
        assertEquals(404, (failure as GameApiException).status)
    }
}

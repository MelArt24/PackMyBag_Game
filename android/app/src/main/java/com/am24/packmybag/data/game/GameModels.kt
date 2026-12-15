@file:kotlinx.serialization.UseSerializers(DecimalStringSerializer::class)

package com.am24.packmybag.data.game

import java.math.BigDecimal
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

internal object DecimalStringSerializer : KSerializer<BigDecimal> {
    override val descriptor = PrimitiveSerialDescriptor("DecimalString", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: BigDecimal) =
        encoder.encodeString(value.toPlainString())

    override fun deserialize(decoder: Decoder): BigDecimal =
        decoder.decodeString().toBigDecimalOrNull() ?: throw SerializationException("Invalid decimal")
}

@Serializable
internal data class Game(
    val id: String,
    val initialCashUsd: BigDecimal,
    val cashBalanceUsd: BigDecimal,
    val status: String,
    val currentDay: Int,
    val maxDays: Int,
    val difficulty: String,
    val targetEquityUsd: BigDecimal,
    val marketTrend: String,
    val progression: ProgressionAward? = null,
)

@Serializable
internal data class DailyReport(
    val gameId: String,
    val clientRequestId: String,
    val completedDay: Int,
    val currentDay: Int,
    val completedDifficulty: String,
    val marketTrend: String,
    val equityUsd: BigDecimal? = null,
    val equityChangeUsd: BigDecimal? = null,
    val currentDifficulty: String? = null,
    val difficultyChanged: Boolean? = null,
    val event: EventReport? = null,
    val startupOutcomes: List<CompletedInvestment> = emptyList(),
    val gameResult: GameResult? = null,
    val progression: ProgressionAward? = null,
)

@Serializable
internal data class EventReport(
    val eventType: String,
    val targetTicker: String?,
    val targetSector: String?,
    val effectRate: BigDecimal?,
    val cashLossUsd: BigDecimal?,
)

@Serializable
internal data class GameResult(
    val status: String,
    val initialCapitalUsd: BigDecimal,
    val finalEquityUsd: BigDecimal,
    val targetEquityUsd: BigDecimal,
    val totalPnlUsd: BigDecimal,
    val returnPercent: BigDecimal,
    val completedDays: Int,
    val tradeCount: Long,
    val completionXp: Int,
)

@Serializable
internal data class MarketAsset(
    val assetId: String,
    val ticker: String,
    val name: String,
    val description: String,
    val sector: String,
    val riskLevel: String,
    val status: String,
    val priceUsd: BigDecimal,
    val changeUsd: BigDecimal,
    val changePct: BigDecimal?,
)

@Serializable
internal data class PricePoint(
    val day: Int,
    val priceUsd: BigDecimal,
)

@Serializable
internal data class Portfolio(
    val simulationId: String,
    val initialCashUsd: BigDecimal,
    val cashBalanceUsd: BigDecimal,
    val currentDay: Int,
    val holdingsValueUsd: BigDecimal,
    val costBasisUsd: BigDecimal,
    val unrealizedPnlUsd: BigDecimal,
    val realizedPnlUsd: BigDecimal,
    val lockedCapitalUsd: BigDecimal,
    val equityUsd: BigDecimal,
    val totalPnlUsd: BigDecimal,
    val totalPnlPct: BigDecimal,
    val holdings: List<Holding>,
)

@Serializable
internal data class Holding(
    val assetId: String,
    val ticker: String,
    val name: String,
    val status: String,
    val quantity: BigDecimal,
    val averageCostUsd: BigDecimal,
    val costBasisUsd: BigDecimal,
    val currentPriceUsd: BigDecimal,
    val marketValueUsd: BigDecimal,
    val unrealizedPnlUsd: BigDecimal,
    val unrealizedPnlPct: BigDecimal?,
)

@Serializable
internal data class PortfolioHistory(
    val simulationId: String,
    val points: List<PortfolioPoint>,
)

@Serializable
internal data class PortfolioPoint(
    val gameDay: Int,
    val cashBalanceUsd: BigDecimal,
    val holdingsValueUsd: BigDecimal,
    val lockedCapitalUsd: BigDecimal,
    val equityUsd: BigDecimal,
)

@Serializable
internal data class TradeExecution(
    val transactionId: String,
    val clientRequestId: String,
    val simulationId: String,
    val assetId: String,
    val side: TradeSide,
    val quantity: BigDecimal,
    val unitPriceUsd: BigDecimal,
    val grossAmountUsd: BigDecimal,
    val feeUsd: BigDecimal,
    val gameDay: Int,
    val realizedPnlUsd: BigDecimal?,
    val executedAt: String,
    val progression: ProgressionAward? = null,
)

@Serializable
internal data class ProgressionAward(
    val newlyUnlockedAchievements: List<AchievementUnlock>,
    val gainedXp: Int,
    val previousLevel: Int,
    val level: Int,
    val totalXp: Int,
)

@Serializable
internal data class AchievementUnlock(
    val code: String,
    val name: String,
    val description: String,
    val xpReward: Int,
    val iconKey: String,
    val unlockedColor: String?,
    val unlockedAt: String,
)

@Serializable
internal data class VentureOdds(
    val probability: BigDecimal,
    val payoutMultiplier: BigDecimal,
)

@Serializable
internal data class VentureTerms(
    val category: String,
    val firstDay: Int,
    val durationDays: Int,
    val success: VentureOdds,
    val partialLoss: VentureOdds,
    val failure: VentureOdds,
)

@Serializable
internal data class VentureOffer(
    val offerId: String,
    val templateCode: String,
    val name: String,
    val sector: String,
    val category: String,
    val availableFromDay: Int,
    val availableUntilDay: Int,
    val lastInvestmentDay: Int,
)

@Serializable
internal data class InvestmentReceipt(
    val investmentId: String,
    val clientRequestId: String,
    val offerId: String,
    val templateCode: String,
    val name: String,
    val category: String,
    val investedDay: Int,
    val maturityDay: Int,
    val amountUsd: BigDecimal,
    val progression: ProgressionAward? = null,
)

@Serializable
internal data class CompletedInvestment(
    val investment: InvestmentReceipt,
    val outcome: String,
    val payoutUsd: BigDecimal,
)

@Serializable
internal data class Ventures(
    val currentDay: Int,
    val cashBalanceUsd: BigDecimal,
    val categories: List<VentureTerms>,
    val offer: VentureOffer?,
    val active: List<InvestmentReceipt>,
    val completed: List<CompletedInvestment>,
)

@Serializable
internal data class NextDayRequest(val clientRequestId: String, val expectedDay: Int)

@Serializable
internal enum class TradeSide { BUY, SELL }

@Serializable
internal data class TradeRequest(
    val clientRequestId: String,
    val simulationId: String,
    val assetId: String,
    val side: TradeSide,
    val quantity: BigDecimal,
    val expectedDay: Int,
)

@Serializable
internal data class InvestRequest(
    val clientRequestId: String,
    val offerId: String,
    val expectedDay: Int,
    val amountUsd: BigDecimal,
)

@Serializable
internal data class TransactionPage(
    val simulationId: String,
    val limit: Int,
    val offset: Int,
    val transactions: List<Transaction>,
)

@Serializable
internal data class Transaction(
    val transactionId: String,
    val clientRequestId: String,
    val simulationId: String,
    val assetId: String,
    val ticker: String,
    val name: String,
    val side: TradeSide,
    val quantity: BigDecimal,
    val unitPriceUsd: BigDecimal,
    val grossAmountUsd: BigDecimal,
    val feeUsd: BigDecimal,
    val gameDay: Int,
    val realizedPnlUsd: BigDecimal?,
    val executedAt: String,
)

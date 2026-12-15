package com.am24.ventures

import com.am24.game.config.*
import com.am24.simulation.*
import com.am24.progression.ProgressionAward
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receiveText
import io.ktor.server.routing.*
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import java.util.UUID

@Serializable
internal data class Odds(val probability: String, val payoutMultiplier: String)

@Serializable
internal data class CategoryTerms(
    val category: String, val firstDay: Int, val durationDays: Int,
    val success: Odds, val partialLoss: Odds, val failure: Odds,
)

@Serializable
internal data class AvailableOffer(
    val offerId: String, val templateCode: String, val name: String, val sector: String,
    val category: String, val availableFromDay: Int, val availableUntilDay: Int, val lastInvestmentDay: Int,
)

@Serializable
internal data class Receipt(
    val investmentId: String, val clientRequestId: String, val offerId: String,
    val templateCode: String, val name: String, val category: String,
    val investedDay: Int, val maturityDay: Int, val amountUsd: String,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val progression: ProgressionAward? = null,
)

@Serializable
internal data class CompletedInvestment(val investment: Receipt, val outcome: String, val payoutUsd: String)

@Serializable
internal data class Overview(
    val currentDay: Int, val cashBalanceUsd: String, val categories: List<CategoryTerms>,
    val offer: AvailableOffer?, val active: List<Receipt>, val completed: List<CompletedInvestment>,
)

internal fun Investment.receipt(template: StartupTemplate) = Receipt(
    id.toString(), order.request.toString(), order.offer.toString(), template.name,
    template.displayName, template.category.name, order.day, maturity, order.amount.toPlainString(),
)

internal fun Investment.completed(template: StartupTemplate): CompletedInvestment {
    val settlement = requireNotNull(result)
    return CompletedInvestment(receipt(template), settlement.outcome, settlement.payout.toPlainString())
}

private fun StartupOutcome.odds() = Odds(probability.toPlainString(), payoutMultiplier.toPlainString())

internal fun overview(run: LockedSimulation, offers: List<Offer>): Overview {
    val categories = StartupConfig.categories.map {
        CategoryTerms(it.name, it.firstDay, it.termDays, it.success.odds(), it.partialLoss.odds(), it.failure.odds())
    }
    val open = offers.singleOrNull { run.active && it.available(run.day) }?.let {
        val template = it.template
        AvailableOffer(it.id.toString(), template.name, template.displayName, template.sector.name,
            template.category.name, it.from, it.until,
            minOf(it.until, StartupConfig.LAST_MATURITY_DAY - template.category.termDays + 1))
    }
    val active = mutableListOf<Receipt>()
    val completed = mutableListOf<CompletedInvestment>()
    for (offer in offers) {
        val investment = offer.investment ?: continue
        if (investment.result == null) active.add(investment.receipt(offer.template))
        else completed.add(investment.completed(offer.template))
    }
    return Overview(run.day, run.cashBalanceUsd.toPlainString(), categories, open, active, completed)
}

@Serializable
private data class InvestBody(val clientRequestId: String, val offerId: String, val expectedDay: JsonPrimitive, val amountUsd: String)

internal fun parseOrder(text: String): Order {
    val body = try {
        Json.decodeFromString<InvestBody>(text)
    } catch (_: SerializationException) {
        throw GameError("INVALID_REQUEST")
    }
    val day = body.expectedDay.takeUnless { it.isString }?.content?.toIntOrNull()
        ?.takeIf { it in 1..GameConfig.DURATION_DAYS } ?: throw GameError("INVALID_REQUEST")
    if (!Regex("[0-9]{1,4}([.][0-9]{1,2})?").matches(body.amountUsd)) throw GameError("INVALID_AMOUNT")
    return Order(body.clientRequestId.asId(), body.offerId.asId(), day,
        body.amountUsd.toBigDecimal().setScale(GameConfig.USD_SCALE))
}

internal fun Route.ventureRoutes(
    list: suspend (UUID, UUID) -> Overview,
    submit: suspend (UUID, UUID, Order) -> Receipt,
) {
    authenticate {
        get("/games/{gameId}/ventures") {
            call.marketResponse { owner, game -> list(owner, game) }
        }
        post("/games/{gameId}/ventures/invest") {
            call.marketResponse { owner, game -> submit(owner, game, parseOrder(call.receiveText())) }
        }
    }
}

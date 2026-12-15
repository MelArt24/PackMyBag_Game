package com.am24.simulation

import com.am24.game.config.DifficultyConfig
import com.am24.game.config.GameConfig
import com.am24.progression.ProgressionAward
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
private data class SimulationResponse(
    val id: String,
    val initialCashUsd: String,
    val cashBalanceUsd: String,
    val status: String,
    val currentDay: Int,
    val maxDays: Int,
    val difficulty: String,
    val targetEquityUsd: String,
    val marketTrend: String,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val progression: ProgressionAward? = null,
)

internal fun Route.simulationRoutes(
    findActive: suspend (UUID) -> Simulation?,
    create: suspend (UUID) -> Simulation?,
) {
    authenticate {
        get("/games/active") {
            val simulation = findActive(call.simulationOwner())
            call.response.header(HttpHeaders.CacheControl, "no-store")
            if (simulation == null) {
                call.respond(HttpStatusCode.NotFound, mapOf("error" to "Active game not found"))
            } else {
                call.respond(HttpStatusCode.OK, simulation.toResponse())
            }
        }

        post("/games") {
            val simulation = create(call.simulationOwner())
            if (simulation == null) {
                call.respond(HttpStatusCode.Conflict, mapOf("error" to "Active game already exists"))
            } else {
                call.response.header(HttpHeaders.CacheControl, "no-store")
                call.respond(HttpStatusCode.Created, simulation.toResponse())
            }
        }
    }
}

internal fun ApplicationCall.simulationOwner(): UUID =
    UUID.fromString(requireNotNull(principal<JWTPrincipal>()).payload.subject)

private fun Simulation.toResponse() = SimulationResponse(
    id = id.toString(),
    initialCashUsd = initialCashUsd.setScale(GameConfig.USD_SCALE).toPlainString(),
    cashBalanceUsd = cashBalanceUsd.setScale(GameConfig.USD_SCALE).toPlainString(),
    status = status,
    currentDay = currentDay,
    maxDays = GameConfig.DURATION_DAYS,
    difficulty = DifficultyConfig.forDay(currentDay).name,
    targetEquityUsd = GameConfig.finalVictoryMinimumUsd.toPlainString(),
    marketTrend = marketTrend.name,
    progression = progression,
)

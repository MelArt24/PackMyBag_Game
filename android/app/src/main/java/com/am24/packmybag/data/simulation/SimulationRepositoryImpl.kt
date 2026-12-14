package com.am24.packmybag.data.simulation

import com.am24.packmybag.data.auth.AuthRepositoryImpl
import com.am24.packmybag.data.network.ApiHttpClient
import com.am24.packmybag.domain.AuthException
import com.am24.packmybag.domain.AuthProblem
import com.am24.packmybag.domain.Simulation
import com.am24.packmybag.domain.SimulationException
import com.am24.packmybag.domain.SimulationProblem
import com.am24.packmybag.domain.SimulationRepository
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

@Serializable
private data class SimulationResponse(
    val id: String,
    val initialCashUsd: String,
    val cashBalanceUsd: String,
    val currentDay: Int,
)

@Serializable
private data class ErrorResponse(val error: String)

internal class SimulationRepositoryImpl(
    private val http: ApiHttpClient,
    private val auth: AuthRepositoryImpl,
) : SimulationRepository {
    private val json = Json { ignoreUnknownKeys = true }
    private val moneyFormat = Regex("[0-9]+\\.[0-9]{2}")

    override suspend fun getActive(sessionId: String): Simulation? {
        val (status, body) = request(sessionId, "GET", "games/active") {
            it == 200 || it == 404
        }
        return when (status) {
            200 -> simulation(body)
            404 if decode<ErrorResponse>(body)?.error == "Active game not found" -> null
            else -> throw SimulationException(SimulationProblem.Service)
        }
    }

    override suspend fun create(sessionId: String): Simulation {
        val (status, body) = request(sessionId, "POST", "games") { it == 201 }
        return when (status) {
            201 -> simulation(body)
            409 -> throw SimulationException(SimulationProblem.Conflict)
            else -> throw SimulationException(SimulationProblem.Service)
        }
    }

    private suspend fun request(
        sessionId: String,
        method: String,
        path: String,
        readBody: (Int) -> Boolean,
    ) = try {
        auth.authenticatedRequest(sessionId) { token ->
            http.request(method, path, bearer = token, readBody = readBody)
        }
    } catch (failure: AuthException) {
        val problem = if (failure.problem == AuthProblem.Connection) SimulationProblem.Connection
        else SimulationProblem.Service
        throw SimulationException(problem)
    }

    private fun simulation(body: String): Simulation {
        val response = decode<SimulationResponse>(body)
            ?: throw SimulationException(SimulationProblem.Service)
        if (response.id.isBlank() ||
            response.currentDay < 1 ||
            !moneyFormat.matches(response.initialCashUsd) ||
            !moneyFormat.matches(response.cashBalanceUsd)
        ) {
            throw SimulationException(SimulationProblem.Service)
        }
        return Simulation(
            response.id,
            response.initialCashUsd.toBigDecimal(),
            response.cashBalanceUsd.toBigDecimal(),
            response.currentDay,
        )
    }

    private inline fun <reified T> decode(body: String): T? = try {
        json.decodeFromString<T>(body)
    } catch (_: SerializationException) {
        null
    }
}

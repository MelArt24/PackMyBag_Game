package com.am24

import com.am24.auth.TokenResponse
import com.am24.portfolio.*
import com.am24.trading.TradingRepository
import com.am24.trading.TradingService
import com.am24.trading.tradingRoutes
import com.am24.ventures.*
import com.am24.database.createDatabasePool
import com.am24.login.LoginRepository
import com.am24.login.LoginService
import com.am24.login.loginRoutes
import com.am24.logout.LogoutRepository
import com.am24.logout.LogoutService
import com.am24.logout.logoutRoutes
import com.am24.progression.AchievementEngine
import com.am24.progression.ProgressionRepository
import com.am24.progression.progressionRoutes
import com.am24.refresh.RefreshRepository
import com.am24.refresh.RefreshService
import com.am24.refresh.refreshRoutes
import com.am24.registration.RegistrationRepository
import com.am24.registration.RegistrationService
import com.am24.registration.registrationRoutes
import com.am24.simulation.SimulationRepository
import com.am24.simulation.SimulationService
import com.am24.simulation.simulationRoutes
import com.am24.simulation.marketRoutes
import com.am24.simulation.MarketRepository
import com.am24.transactions.TransactionHistoryRepository
import com.am24.transactions.transactionHistoryRoutes
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import java.util.UUID

// During the development of this function,
// I lost someone dear to me. In loving memory.
// 22.11.2026

fun Application.configureRouting() {
    val accessTokens = AccessTokens(environment.config)
    configureSecurity(accessTokens)
    val pool = createDatabasePool()
    val repository = RegistrationRepository(pool)
    val registrationService = RegistrationService(repository)
    val loginService = LoginService(LoginRepository(pool), accessTokens)
    val refreshService = RefreshService(RefreshRepository(pool), accessTokens)
    val logoutService = LogoutService(LogoutRepository(pool))
    val achievements = AchievementEngine(ProgressionRepository(pool))
    val simulationService = SimulationService(SimulationRepository(pool))
    val transactionHistory = TransactionHistoryRepository(pool)

    configureRoutes(loginService::login, refreshService::refresh, registrationService::register, logoutService::logout)
    routing {
        simulationRoutes(simulationService::findActive, simulationService::create)
        marketRoutes(MarketRepository(pool))
        val ventures = VentureRepository(pool)
        ventureRoutes(ventures::list, ventures::submit)
        tradingRoutes(TradingService(TradingRepository(pool))::execute)
        val portfolio = PortfolioService(PortfolioRepository(pool))
        portfolioRoutes(portfolio::find)
        portfolioHistoryRoutes(portfolio::history)
        transactionHistoryRoutes(transactionHistory::findPage)
        progressionRoutes(achievements::refresh)
    }
}

internal fun Application.configureRoutes(
    login: (suspend (String, String) -> TokenResponse?)? = null,
    refresh: (suspend (String) -> TokenResponse?)? = null,
    register: suspend (String, String, String) -> UUID,
    logout: (suspend (UUID, UUID) -> Unit)? = null,
) {
    routing {
        get("/") {
            call.respondText("Hello, World!")
        }
        get("/json/kotlinx-serialization") {
            call.respond(mapOf("hello" to "world"))
        }
        registrationRoutes(register)
        if (login != null) loginRoutes(login)
        if (refresh != null) refreshRoutes(refresh)
        if (logout != null) logoutRoutes(logout)
    }
}

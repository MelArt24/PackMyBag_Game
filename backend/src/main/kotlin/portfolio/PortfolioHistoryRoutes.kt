package com.am24.portfolio

import io.ktor.server.auth.authenticate
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import java.util.UUID

internal fun Route.portfolioHistoryRoutes(find: suspend (UUID, UUID?) -> PortfolioHistory?) {
    authenticate {
        get("/portfolio/history") {
            call.respondForSimulation { owner, game -> find(owner, game) }
        }
    }
}

package com.am24.progression

import io.ktor.http.HttpHeaders
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

private val ProgressionNoStore = createRouteScopedPlugin("ProgressionNoStore") {
    onCall { call -> call.response.header(HttpHeaders.CacheControl, "no-store") }
}

internal fun Route.progressionRoutes(
    refresh: suspend (UUID) -> AccountProgression,
) {
    authenticate {
        get("/profile") {
            val account = refresh(call.progressionUserId())
            call.respond(buildJsonObject {
                put("userId", account.userId.toString())
                put("nickname", account.nickname)
                put("email", account.email)
                put("createdAt", account.createdAt.toString())
                putProgression(account)
            })
        }.install(ProgressionNoStore)
        get("/achievements") {
            val account = refresh(call.progressionUserId())
            call.respond(buildJsonObject {
                put("achievements", JsonArray(account.achievements.sortedBy { it.code }.map { it.toJson() }))
            })
        }.install(ProgressionNoStore)
    }
}

private fun ApplicationCall.progressionUserId(): UUID =
    UUID.fromString(requireNotNull(principal<JWTPrincipal>()).payload.subject)

private fun JsonObjectBuilder.putProgression(account: AccountProgression) {
    val progress = account.progress
    put("totalXp", progress.totalXp)
    put("level", progress.level)
    put("currentLevelMinXp", progress.currentLevelMinXp)
    put("nextLevelMinXp", progress.nextLevelMinXp)
    put("xpIntoLevel", progress.xpIntoLevel)
    put("xpToNextLevel", progress.xpToNextLevel)
    put("xpRequiredForLevel", progress.xpRequiredForLevel)
    put("levelProgress", progress.levelProgress)
    put("unlockedAchievements", account.unlockedAchievements)
    put("totalAchievements", account.totalAchievements)
}

private fun Achievement.toJson(): JsonObject = buildJsonObject {
    put("code", code)
    put("name", name)
    put("description", description)
    put("xpReward", xpReward)
    put("iconKey", iconKey)
    put("unlockedColor", unlockedColor?.let(::JsonPrimitive) ?: JsonNull)
    put("isUnlocked", isUnlocked)
    put("unlockedAt", unlockedAt?.let { JsonPrimitive(it.toString()) } ?: JsonNull)
}

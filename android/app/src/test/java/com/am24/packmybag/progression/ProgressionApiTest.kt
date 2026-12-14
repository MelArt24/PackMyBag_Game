package com.am24.packmybag.progression

import com.am24.packmybag.R
import com.am24.packmybag.data.network.HttpResponse
import com.am24.packmybag.data.progression.ProgressionApi
import com.am24.packmybag.domain.ProgressionException
import com.am24.packmybag.domain.ProgressionProblem
import com.am24.packmybag.presentation.progression.achievementColor
import com.am24.packmybag.presentation.progression.achievementIcon
import java.time.Instant
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ProgressionApiTest {
    @Test
    fun decodesProfileWithLongThresholdsAndServerProgress() = runBlocking {
        val api = ProgressionApi { session, method, path, body ->
            assertEquals("session", session)
            assertEquals("GET", method)
            assertEquals("profile", path)
            assertNull(body)
            HttpResponse(200, """{"userId":"uid","nickname":"Test","email":"test@example.com",
                "createdAt":"2026-12-01T09:00:00.123456Z",$numbers}""")
        }
        val profile = api.profile("session")
        assertEquals("uid", profile.userId)
        assertEquals("Test", profile.nickname)
        assertEquals("test@example.com", profile.email)
        assertEquals(Instant.parse("2026-12-01T09:00:00.123456Z"), profile.createdAt)
        assertEquals(2_147_500_000L, profile.progression.nextLevelMinXp)
        assertEquals(0.2, profile.progression.levelProgress, 0.0)
        assertEquals(1, profile.progression.unlockedAchievements)
    }

    @Test
    fun decodesExplicitNullsAndKeepsUnrecognizedMetadata() = runBlocking {
        val api = ProgressionApi { _, _, path, _ ->
            assertEquals("achievements", path)
            HttpResponse(200, """{"achievements":[$locked]}""")
        }
        val item = api.achievements("session").single()
        assertFalse(item.isUnlocked)
        assertNull(item.unlockedColor)
        assertNull(item.unlockedAt)
        assertEquals("future_icon", item.iconKey)
        assertEquals("A backend description.", item.description)
        assertEquals(20L, item.xpReward)
        assertEquals(R.drawable.ic_achievement_award, achievementIcon(item.iconKey))
        assertEquals(R.drawable.ic_stocks, achievementIcon("achievement_long_view"))
        assertNull(achievementColor("broken"))
        assertNull(achievementColor("#FFEEDDCC"))
        assertEquals(0xFF7BBBE2L, achievementColor("#7bbbe2"))
    }

    private val numbers = """"totalXp":20,"level":1,"currentLevelMinXp":0,"nextLevelMinXp":2147500000,
        "xpIntoLevel":20,"xpToNextLevel":80,"xpRequiredForLevel":100,
        "levelProgress":0.2,"unlockedAchievements":1,"totalAchievements":2"""
    private val locked = """{"code":"LONG_VIEW","name":"Long View","description":"A backend description.",
        "xpReward":20,"iconKey":"future_icon","unlockedColor":null,"isUnlocked":false,"unlockedAt":null}"""
}

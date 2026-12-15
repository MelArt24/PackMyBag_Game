package com.am24.progression

import java.sql.Connection
import java.sql.ResultSet
import java.time.OffsetDateTime
import java.util.UUID
import javax.sql.DataSource

internal class ProgressionRepository(private val dataSource: DataSource) {
    fun readProgression(userId: UUID): AccountProgression = dataSource.connection.use { connection ->
        connection.prepareStatement(
            """
            SELECT u.id, u.nickname, u.email, u.created_at, p.total_xp, catalog.*
            FROM users u JOIN user_progress p ON p.user_id = u.id
            LEFT JOIN LATERAL (
                SELECT a.code, a.name, a.description, a.xp_reward, a.icon_key, a.unlocked_color, ua.unlocked_at
                FROM achievements a
                LEFT JOIN user_achievements ua ON ua.achievement_id = a.id AND ua.user_id = u.id
                WHERE a.code = ANY (?) AND (a.is_active OR ua.achievement_id IS NOT NULL)
            ) catalog ON TRUE
            WHERE u.id = ?
            ORDER BY catalog.code
            """.trimIndent(),
        ).use { statement ->
            val codes = connection.createArrayOf("varchar", AchievementCode.entries.map { it.name }.toTypedArray())
            try {
                statement.setArray(1, codes)
                statement.setObject(2, userId)
                statement.executeQuery().use { rows ->
                    check(rows.next()) { "Missing account progression" }
                    val nickname = rows.getString("nickname")
                    val email = rows.getString("email")
                    val createdAt = rows.getObject("created_at", OffsetDateTime::class.java).toInstant()
                    val progress = calculateLevelProgress(rows.getInt("total_xp"))
                    val achievements = buildList {
                        do {
                            if (rows.getString("code") != null) add(rows.readAchievement())
                        } while (rows.next())
                    }
                    AccountProgression(userId, nickname, email, createdAt, progress, achievements)
                }
            } finally {
                codes.free()
            }
        }
    }
}

// The game operation owns this transaction and holds its simulation lock.
internal fun Connection.awardProgression(
    userId: UUID, candidates: Set<AchievementCode>, completionXp: Int = 0,
): ProgressionAward {
    val before = prepareStatement(
        "SELECT total_xp FROM user_progress WHERE user_id = ? FOR NO KEY UPDATE",
    ).use { statement ->
        statement.setObject(1, userId)
        statement.executeQuery().use { rows ->
            check(rows.next()) { "Missing account progression" }
            rows.getInt("total_xp")
        }
    }
    val unlocked = if (candidates.isEmpty()) emptyList() else prepareStatement(
        """
        WITH eligible AS (
            SELECT id, code, name, description, xp_reward, icon_key, unlocked_color
            FROM achievements WHERE is_active AND code = ANY (?)
        ), inserted AS (
            INSERT INTO user_achievements (user_id, achievement_id, unlocked_at)
            SELECT ?, id, clock_timestamp() FROM eligible ORDER BY id
            ON CONFLICT (user_id, achievement_id) DO NOTHING
            RETURNING achievement_id, unlocked_at
        )
        SELECT eligible.*, inserted.unlocked_at
        FROM inserted JOIN eligible ON eligible.id = inserted.achievement_id
        ORDER BY eligible.code
        """.trimIndent(),
    ).use { statement ->
        val codes = createArrayOf("varchar", candidates.map { it.name }.toTypedArray())
        try {
            statement.setArray(1, codes)
            statement.setObject(2, userId)
            statement.executeQuery().use { rows ->
                buildList {
                    while (rows.next()) add(rows.readAchievement())
                }
            }
        } finally {
            codes.free()
        }
    }
    val award = progressionAward(before, unlocked, completionXp)
    if (award.gainedXp > 0) {
        prepareStatement(
            "UPDATE user_progress SET total_xp = ?, updated_at = clock_timestamp() WHERE user_id = ?",
        ).use { statement ->
            statement.setInt(1, award.totalXp)
            statement.setObject(2, userId)
            check(statement.executeUpdate() == 1)
        }
    }
    return award
}

private fun ResultSet.readAchievement() = Achievement(
    getString("code"), getString("name"), getString("description"), getInt("xp_reward"),
    getString("icon_key"), getString("unlocked_color"),
    getObject("unlocked_at", OffsetDateTime::class.java)?.toInstant(),
)

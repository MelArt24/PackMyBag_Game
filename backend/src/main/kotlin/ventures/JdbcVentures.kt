package com.am24.ventures

import com.am24.game.config.StartupConfig
import com.am24.game.config.StartupTemplate
import com.am24.simulation.*
import com.am24.portfolio.calculatePortfolio
import com.am24.portfolio.readPortfolio
import com.am24.progression.AchievementEngine
import com.am24.progression.ProgressionAward
import kotlinx.serialization.json.Json
import java.sql.Connection
import java.util.UUID
import javax.sql.DataSource

internal interface VentureStore {
    fun offers(): List<Offer>
    fun publish(template: StartupTemplate, day: Int)
    fun complete(investment: Investment)
}

internal class VentureRepository(private val pool: DataSource) {
    private suspend fun <T> locked(owner: UUID, game: UUID, action: (LockedSimulation, JdbcVentures) -> T) =
        pool.gameTransaction { db ->
            val run = db.lockSimulation(game)?.takeIf { it.userId == owner } ?: throw GameError("GAME_NOT_FOUND")
            action(run, JdbcVentures(db, game))
        }

    suspend fun list(owner: UUID, game: UUID) = locked(owner, game) { run, store ->
        overview(run, store.offers())
    }

    suspend fun submit(owner: UUID, game: UUID, order: Order) = locked(owner, game) { run, store ->
        val offers = store.offers()
        val investment = invest(run, offers, order) { store.insert(owner, it) }
        investment.receipt(offers.single { it.id == order.offer }.template).copy(progression = investment.progression)
    }
}

internal class JdbcVentures(private val db: Connection, private val game: UUID) : VentureStore {
    // At most 15 offer windows per game. Read the ledger once under the simulation lock.
    override fun offers(): List<Offer> = db.prepareStatement("""
        SELECT o.id, o.template_code, o.category, o.available_from_day, o.available_until_day,
               i.id AS investment_id, i.client_request_id, i.invested_day, i.amount_usd,
               i.maturity_day, i.outcome, i.payout_usd, i.progression_data
        FROM startup_offers o LEFT JOIN startup_investments i
          ON i.simulation_id = o.simulation_id AND i.offer_id = o.id
        WHERE o.simulation_id = ? ORDER BY o.available_from_day
    """).use { sql ->
        sql.setObject(1, game)
        sql.executeQuery().use { rows ->
            buildList {
                while (rows.next()) {
                    val id = rows.getObject("id", UUID::class.java)
                    val template = StartupTemplate.valueOf(rows.getString("template_code"))
                    check(template.category.name == rows.getString("category"))
                    val investment = rows.getObject("investment_id", UUID::class.java)?.let {
                        val order = Order(rows.getObject("client_request_id", UUID::class.java), id,
                            rows.getInt("invested_day"), rows.getBigDecimal("amount_usd"))
                        Investment(it, order, rows.getInt("maturity_day"), rows.getString("outcome")?.let { name ->
                            Settlement(name, rows.getBigDecimal("payout_usd"))
                        }, rows.getString("progression_data")?.let { data -> Json.decodeFromString<ProgressionAward>(data) })
                    }
                    add(Offer(id, template, rows.getInt("available_from_day"),
                        rows.getInt("available_until_day"), investment))
                }
            }
        }
    }

    fun insert(owner: UUID, investment: Investment): ProgressionAward {
        val order = investment.order
        db.prepareStatement("""
            INSERT INTO startup_investments
              (simulation_id, id, offer_id, client_request_id, amount_usd, invested_day, maturity_day)
            VALUES (?, ?, ?, ?, ?, ?, ?)
        """).use { sql ->
            sql.setObject(1, game)
            sql.setObject(2, investment.id)
            sql.setObject(3, order.offer)
            sql.setObject(4, order.request)
            sql.setBigDecimal(5, order.amount)
            sql.setInt(6, order.day)
            sql.setInt(7, investment.maturity)
            check(sql.executeUpdate() == 1)
        }
        db.prepareStatement("UPDATE simulation_runs SET cash_balance_usd = cash_balance_usd - ? WHERE id = ?").use {
            it.setBigDecimal(1, order.amount)
            it.setObject(2, game)
            check(it.executeUpdate() == 1)
        }
        val equity = calculatePortfolio(checkNotNull(db.readPortfolio(owner, game))).equityUsd
        val award = AchievementEngine(db, owner).startupInvestment(equity)
        db.prepareStatement("UPDATE startup_investments SET progression_data = ?::jsonb WHERE simulation_id = ? AND id = ?").use {
            it.setString(1, Json.encodeToString(award))
            it.setObject(2, game)
            it.setObject(3, investment.id)
            check(it.executeUpdate() == 1)
        }
        return award
    }

    override fun publish(template: StartupTemplate, day: Int) {
        db.prepareStatement("""
            INSERT INTO startup_offers
              (simulation_id, template_code, category, available_from_day, available_until_day)
            VALUES (?, ?, ?, ?, ?)
        """).use {
            it.setObject(1, game)
            it.setString(2, template.name)
            it.setString(3, template.category.name)
            it.setInt(4, day)
            it.setInt(5, day + StartupConfig.OFFER_DURATION_DAYS - 1)
            check(it.executeUpdate() == 1)
        }
    }

    override fun complete(investment: Investment) {
        val result = requireNotNull(investment.result)
        db.prepareStatement("""
            UPDATE startup_investments SET status = 'RESOLVED', outcome = ?, payout_usd = ?
            WHERE simulation_id = ? AND id = ? AND status = 'ACTIVE' AND maturity_day = ?
        """).use {
            it.setString(1, result.outcome)
            it.setBigDecimal(2, result.payout)
            it.setObject(3, game)
            it.setObject(4, investment.id)
            it.setInt(5, investment.maturity)
            check(it.executeUpdate() == 1)
        }
    }
}

package com.am24.progression

import com.am24.portfolio.Portfolio
import java.time.Duration
import java.time.Instant

internal enum class AchievementCode {
    ACCOUNT_OPENED, LONG_VIEW, FIRST_STEPS, FIRST_SALE, ACTIVE_TRADER, MARKET_VETERAN,
    DIVERSIFIED, PORTFOLIO_BUILDER, INTO_THE_GREEN, BULL_RIDER, MARKET_MASTER,
    REALITY_CHECK, PATIENT_INVESTOR, LONG_TERM_INVESTOR,
}

internal data class AccountActivity(val hasSimulation: Boolean, val buys: Int, val sells: Int)

internal object AchievementRules {
    fun account(activity: AccountActivity): Set<AchievementCode> = buildSet {
        if (activity.hasSimulation) add(AchievementCode.ACCOUNT_OPENED)
        if (activity.buys >= 1) add(AchievementCode.FIRST_STEPS)
        if (activity.sells >= 1) add(AchievementCode.FIRST_SALE)
        val trades = activity.buys.toLong() + activity.sells
        if (trades >= 10) add(AchievementCode.ACTIVE_TRADER)
        if (trades >= 50) add(AchievementCode.MARKET_VETERAN)
    }

    fun diversification(portfolio: Portfolio): Set<AchievementCode> = buildSet {
        val assets = portfolio.holdings.asSequence().map { it.position }
            .filter { it.quantity.signum() > 0 }.map { it.assetId }.toSet().size
        if (assets >= 3) add(AchievementCode.DIVERSIFIED)
        if (assets >= 5) add(AchievementCode.PORTFOLIO_BUILDER)
    }

    fun performance(portfolio: Portfolio): Set<AchievementCode> = buildSet {
        val total = portfolio.equityUsd
        val initial = portfolio.state.initialCashUsd
        if (total >= initial * "1.05".toBigDecimal()) add(AchievementCode.INTO_THE_GREEN)
        if (total >= initial * "1.10".toBigDecimal()) add(AchievementCode.BULL_RIDER)
        if (total >= initial * "1.25".toBigDecimal()) add(AchievementCode.MARKET_MASTER)
        if (total <= initial * "0.90".toBigDecimal()) add(AchievementCode.REALITY_CHECK)
    }

    fun duration(startedAt: Instant, now: Instant): Set<AchievementCode> = buildSet {
        val elapsed = Duration.between(startedAt, now)
        if (elapsed >= Duration.ofDays(7)) add(AchievementCode.PATIENT_INVESTOR)
        if (elapsed >= Duration.ofDays(30)) add(AchievementCode.LONG_TERM_INVESTOR)
    }
}

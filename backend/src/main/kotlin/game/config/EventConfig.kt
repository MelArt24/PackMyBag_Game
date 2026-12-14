package com.am24.game.config

import java.math.BigDecimal

enum class EventTarget { GLOBAL, SECTOR, COMPANY, PERSONAL }

enum class EventTemplate(
    val target: EventTarget,
    val effectRate: ClosedRange<BigDecimal>? = null,
    val firstDay: Int = 1,
    val cashLossUsd: ClosedRange<BigDecimal>? = null,
) {
    ECONOMIC_BOOM(EventTarget.GLOBAL, BigDecimal("0.08")..BigDecimal("0.15")),
    MARKET_CRASH(EventTarget.GLOBAL, BigDecimal("-0.25")..BigDecimal("-0.15"), firstDay = 13),
    SECTOR_BOOM(EventTarget.SECTOR, BigDecimal("0.08")..BigDecimal("0.15")),
    SECTOR_CRISIS(EventTarget.SECTOR, BigDecimal("-0.20")..BigDecimal("-0.10")),
    COMPANY_SUCCESS(EventTarget.COMPANY, BigDecimal("0.10")..BigDecimal("0.30")),
    CORPORATE_SCANDAL(EventTarget.COMPANY, BigDecimal("-0.30")..BigDecimal("-0.15")),
    BANKRUPTCY(EventTarget.COMPANY, BigDecimal("-1")..BigDecimal("-1"), firstDay = 25),
    // Actual loss is capped at available cash.
    UNEXPECTED_EXPENSES(EventTarget.PERSONAL, cashLossUsd = BigDecimal("200.00")..BigDecimal("500.00"));

    val isNegative get() = cashLossUsd != null || effectRate!!.endInclusive.signum() < 0
    val scalesWithDifficulty get() = isNegative && this != BANKRUPTCY && this != UNEXPECTED_EXPENSES
}

object EventConfig {
    const val MAX_EVENTS_PER_DAY = 1
    const val MAX_BANKRUPTCIES_PER_RUN = 3
    val templates = EventTemplate.entries
    val targetWeights = mapOf(
        EventTarget.GLOBAL to BigDecimal("0.15"),
        EventTarget.SECTOR to BigDecimal("0.30"),
        EventTarget.COMPANY to BigDecimal("0.40"),
        EventTarget.PERSONAL to BigDecimal("0.15"),
    )

    // Relative company weights independent of holdings, only after choosing bankruptcy.
    val bankruptcyTargetWeights = mapOf(RiskLevel.LOW to 1, RiskLevel.MEDIUM to 3, RiskLevel.HIGH to 6)

    fun isEligible(template: EventTemplate, day: Int, priorBankruptcies: Int): Boolean =
        day in template.firstDay..GameConfig.DURATION_DAYS &&
            (template != EventTemplate.BANKRUPTCY || priorBankruptcies < MAX_BANKRUPTCIES_PER_RUN)

    // Open: template weights (including bankruptcy), combining polarity with
    // target weights, and whether to reselect or skip an unavailable event.
}

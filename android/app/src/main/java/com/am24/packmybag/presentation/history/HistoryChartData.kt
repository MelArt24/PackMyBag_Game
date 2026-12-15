package com.am24.packmybag.presentation.history

import com.am24.packmybag.data.game.PricePoint

internal enum class HistoryPeriod(val days: Int?) {
    Week(7), Fortnight(14), Month(30), All(null),
}

internal fun List<PricePoint>.forPeriod(period: HistoryPeriod): List<PricePoint> {
    val sorted = sortedBy { it.day }
    val days = period.days ?: return sorted
    val lastDay = sorted.lastOrNull()?.day ?: return sorted
    return sorted.filter { it.day > lastDay - days }
}

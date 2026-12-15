package com.am24.game.market

import com.am24.game.config.GameConfig
import java.math.BigDecimal
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.SplittableRandom

internal enum class Mechanic { GLOBAL, COMPANY, VOLATILITY, EVENT, STARTUP_OFFER, STARTUP_OUTCOME }

internal class MarketRandom(seed: Long, day: Int, mechanic: Mechanic, ticker: String = "") {
    private val random: SplittableRandom

    init {
        val key = "market-v1|$seed|$day|${mechanic.name}|$ticker"
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        random = SplittableRandom(ByteBuffer.wrap(digest).long)
    }

    fun probability(): BigDecimal {
        val bound = BigDecimal.ONE.movePointRight(GameConfig.RATE_SCALE).intValueExact()
        return BigDecimal.valueOf(random.nextInt(bound).toLong(), GameConfig.RATE_SCALE)
    }

    fun trend(rates: ClosedRange<BigDecimal>, days: IntRange) =
        Trend(sample(rates), random.nextInt(days.first, days.last + 1))

    fun sample(range: ClosedRange<BigDecimal>, scale: Int = GameConfig.RATE_SCALE): BigDecimal {
        val min = range.start.movePointRight(scale).intValueExact()
        val max = range.endInclusive.movePointRight(scale).intValueExact()
        return BigDecimal.valueOf(random.nextInt(min, max + 1).toLong(), scale)
    }
}

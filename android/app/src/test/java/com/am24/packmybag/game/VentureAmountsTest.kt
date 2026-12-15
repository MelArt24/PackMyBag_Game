package com.am24.packmybag.game

import com.am24.packmybag.R
import com.am24.packmybag.data.game.InvestmentReceipt
import com.am24.packmybag.data.game.VentureOdds
import com.am24.packmybag.data.game.VentureOffer
import com.am24.packmybag.data.game.Ventures
import com.am24.packmybag.presentation.game.investmentAmount
import com.am24.packmybag.presentation.game.investmentRestriction
import com.am24.packmybag.presentation.game.payout
import org.junit.Assert.*
import org.junit.Test

class VentureAmountsTest {
    @Test
    fun amountRespectsCentPrecisionCashAndOrderLimits() {
        val cash = "250.50".toBigDecimal()
        assertEquals("250.50".toBigDecimal(), investmentAmount("250,50", cash, ','))
        assertEquals("100.00".toBigDecimal(), investmentAmount("100", cash))
        assertEquals("3000.00".toBigDecimal(), investmentAmount("3000", "4000".toBigDecimal()))
        for (invalid in listOf("99.99", "250.51", "100.001", "1e2", "1,000.00")) {
            assertNull(investmentAmount(invalid, cash))
        }
        assertNull(investmentAmount("3000.01", "4000".toBigDecimal()))
    }

    @Test
    fun payoutRoundsHalfUpBeforeProfitOrLoss() {
        val amount = "100.01".toBigDecimal()
        val odds = VentureOdds("0.30".toBigDecimal(), "0.50".toBigDecimal())
        assertEquals("50.01".toBigDecimal(), odds.payout(amount))
        assertEquals("-50.00".toBigDecimal(), odds.payout(amount) - amount)
        assertEquals("0.00".toBigDecimal(), odds.copy(payoutMultiplier = "0".toBigDecimal()).payout(amount))
    }

    @Test
    fun offerChecksInclusiveDatesCashAndConcurrentCommitments() {
        val offer = VentureOffer("offer", "template", "Startup", "ENERGY", "GROWTH", 52, 54, 53)
        val active = List(3) {
            InvestmentReceipt("investment-$it", "request-$it", "offer-$it", "template", "Startup",
                "GROWTH", 51, 57, "100.00".toBigDecimal())
        }
        val overview = Ventures(53, "100.00".toBigDecimal(), emptyList(), offer, emptyList(), emptyList())
        assertNull(overview.investmentRestriction(offer))
        assertEquals(R.string.venture_unavailable, overview.copy(currentDay = 54).investmentRestriction(offer))
        assertEquals(R.string.venture_limit, overview.copy(active = active).investmentRestriction(offer))
        assertEquals(R.string.venture_insufficient_cash,
            overview.copy(cashBalanceUsd = "99.99".toBigDecimal()).investmentRestriction(offer))
    }
}

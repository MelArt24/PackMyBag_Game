package com.am24.packmybag.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.am24.packmybag.data.trading.TradeSide
import com.am24.packmybag.data.trading.TradingApi
import com.am24.packmybag.data.trading.TradingRepository
import com.am24.packmybag.domain.CatalogAsset
import com.am24.packmybag.presentation.simulation.SimulationViewModel
import java.math.BigDecimal
import java.math.RoundingMode
import kotlinx.coroutines.CoroutineScope

internal class TradingViewModel(
    simulation: SimulationViewModel,
    api: TradingApi,
    private val investments: InvestmentState,
    onTradeSuccess: (String) -> Unit = {},
    scope: CoroutineScope? = null,
) : ViewModel() {
    private val repository = TradingRepository(
        simulation.session, api, simulation::activeSimulation, simulation::refreshActive, scope ?: viewModelScope,
        { sessionId, simulationId ->
            investments.tradeExecuted(sessionId, simulationId)
            onTradeSuccess(sessionId)
        },
    )
    val state = repository.state

    fun submit(sessionId: String, asset: CatalogAsset, side: TradeSide, input: String): Boolean {
        val quantity = tradeQuantity(input, asset.quantityStep) ?: return false
        if (side == TradeSide.SELL) {
            val limit = investments.sellLimit(sessionId, asset.id.toString())
            if (limit != null && quantity > limit) return false
        }
        return repository.submit(sessionId, asset, side, quantity)
    }

    fun retry(sessionId: String) = repository.retry(sessionId)

    fun dismiss(sessionId: String, requestId: String) = repository.dismiss(sessionId, requestId)
}

private val quantityFormat = Regex("[0-9]+(\\.[0-9]+)?")

internal fun tradeQuantity(input: String, step: BigDecimal): BigDecimal? {
    if (input.length > 64 || !quantityFormat.matches(input) || step.signum() <= 0) return null
    val quantity = input.toBigDecimal().stripTrailingZeros()
    return quantity.takeIf {
        it.signum() > 0 && it.scale() <= 12 &&
            it.precision() - it.scale() <= 16 && it.remainder(step).signum() == 0
    }
}

internal fun estimatedTradeAmount(priceUsd: BigDecimal?, quantity: BigDecimal): BigDecimal? =
    priceUsd?.takeIf { it.signum() > 0 }?.multiply(quantity)?.setScale(2, RoundingMode.HALF_UP)

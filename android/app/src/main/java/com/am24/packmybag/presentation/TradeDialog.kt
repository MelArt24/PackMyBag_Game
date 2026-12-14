package com.am24.packmybag.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.am24.packmybag.R
import com.am24.packmybag.data.trading.BalanceRefresh
import com.am24.packmybag.data.trading.TradeError
import com.am24.packmybag.data.trading.TradeSide
import com.am24.packmybag.data.trading.TradeState
import com.am24.packmybag.data.trading.TradeStatus
import com.am24.packmybag.domain.CatalogAsset
import java.math.BigDecimal

@Composable
internal fun TradeDialog(
    asset: CatalogAsset,
    currentPriceUsd: BigDecimal?,
    side: TradeSide,
    cashBalance: BigDecimal?,
    blocked: Boolean,
    portfolio: PortfolioUiState,
    onRefreshHoldings: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var input by rememberSaveable(asset.id.toString(), side.name) { mutableStateOf("") }
    val quantity = tradeQuantity(input, asset.quantityStep)
    val canTrade = currentPriceUsd?.signum() == 1
    val estimate = quantity?.let { estimatedTradeAmount(currentPriceUsd, it) }
    val assetId = asset.id.toString()
    val sellLimit = portfolio.sellLimit(assetId)
    val exceedsHolding = side == TradeSide.SELL && quantity != null && sellLimit != null && quantity > sellLimit
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(side.label, asset.ticker)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.trade_cash_balance, portfolioMoney(cashBalance)))
                if (side == TradeSide.SELL) {
                    val available = portfolio.availableQuantity(assetId)
                    val availableText = available?.displayDecimal() ?: stringResource(R.string.portfolio_placeholder)
                    Text(stringResource(R.string.trade_available_quantity, availableText))
                    Text(stringResource(R.string.trade_holdings_estimate))
                    if (portfolio.problem != null || portfolio.missing) PortfolioFeedback(portfolio)
                    TextButton(onClick = onRefreshHoldings, enabled = !portfolio.loading) {
                        Text(stringResource(if (portfolio.loading) R.string.portfolio_refreshing else R.string.portfolio_refresh))
                    }
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { if (it.length <= 64) input = it },
                    label = { Text(stringResource(R.string.trade_quantity)) },
                    isError = (input.isNotEmpty() && quantity == null) || exceedsHolding,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    supportingText = {
                        if (exceedsHolding) Text(stringResource(R.string.trade_insufficient_holdings))
                        else Text(stringResource(R.string.trade_step, asset.quantityStep.displayDecimal()))
                    },
                )
                if (estimate != null) Text(stringResource(R.string.trade_estimate, formatUsd(estimate)))
                if (!canTrade) Text(stringResource(R.string.asset_trading_unavailable))
            }
        },
        confirmButton = {
            TextButton(enabled = !blocked && quantity != null && !exceedsHolding && canTrade, onClick = { onConfirm(input) }) {
                Text(stringResource(R.string.trade_confirm))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.trade_cancel)) } },
    )
}

@Composable
internal fun TradeFeedback(state: TradeState, onRetry: () -> Unit, onDismiss: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(state.request.side.label, state.ticker), style = MaterialTheme.typography.titleMedium)
        when (val status = state.status) {
            TradeStatus.Submitting -> Text(stringResource(R.string.trade_submitting, state.request.quantity))
            TradeStatus.Uncertain -> {
                Text(stringResource(R.string.trade_uncertain, state.request.quantity))
                TextButton(onClick = onRetry) { Text(stringResource(R.string.trade_retry)) }
            }
            is TradeStatus.Rejected -> Text(stringResource(status.error.message), color = MaterialTheme.colorScheme.error)
            is TradeStatus.Executed -> {
                val trade = status.trade
                Text(stringResource(R.string.trade_executed, trade.quantity.stripTrailingZeros().toPlainString()))
                Text(stringResource(R.string.trade_unit_price, formatUsd(trade.unitPriceUsd)))
                Text(stringResource(R.string.trade_gross, formatUsd(trade.grossAmountUsd)))
                Text(stringResource(R.string.trade_fee, formatUsd(trade.feeUsd)))
                Text(stringResource(R.string.trade_executed_at, trade.executedAt))
                when (status.balance) {
                    BalanceRefresh.Refreshing -> Text(stringResource(R.string.trade_balance_refreshing))
                    BalanceRefresh.Failed -> Text(stringResource(R.string.trade_balance_failed))
                    BalanceRefresh.Updated -> Unit
                }
            }
        }
        if (!state.blocksNewTrade) {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.home_close)) }
        }
    }
}

private val TradeSide.label: Int
    get() = when (this) {
        TradeSide.BUY -> R.string.trade_buy
        TradeSide.SELL -> R.string.trade_sell
    }

private val TradeError.message: Int
    get() = when (this) {
        TradeError.INVALID_REQUEST -> R.string.trade_invalid_request
        TradeError.INVALID_QUANTITY -> R.string.trade_invalid_quantity
        TradeError.UNSUPPORTED_PRECISION -> R.string.trade_unsupported_precision
        TradeError.QUANTITY_STEP_MISMATCH -> R.string.trade_quantity_step_mismatch
        TradeError.SIMULATION_NOT_FOUND -> R.string.trade_simulation_not_found
        TradeError.ASSET_NOT_FOUND -> R.string.trade_asset_not_found
        TradeError.IDEMPOTENCY_CONFLICT -> R.string.trade_idempotency_conflict
        TradeError.SIMULATION_INACTIVE -> R.string.trade_simulation_inactive
        TradeError.UNSUPPORTED_ASSET -> R.string.trade_unsupported_asset
        TradeError.ZERO_GROSS_AMOUNT -> R.string.trade_zero_gross_amount
        TradeError.NUMERIC_OVERFLOW -> R.string.trade_numeric_overflow
        TradeError.INSUFFICIENT_CASH -> R.string.trade_insufficient_cash
        TradeError.INSUFFICIENT_HOLDINGS -> R.string.trade_insufficient_holdings
        TradeError.QUOTE_UNAVAILABLE -> R.string.trade_quote_unavailable
        TradeError.UNKNOWN -> R.string.trade_unknown_rejection
    }

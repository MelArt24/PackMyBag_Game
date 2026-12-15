package com.am24.packmybag.presentation.game

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.am24.packmybag.R
import com.am24.packmybag.presentation.elements.GameSection
import com.am24.packmybag.presentation.elements.gameShape
import com.am24.packmybag.presentation.elements.gameSurface
import com.am24.packmybag.data.game.MarketAsset
import com.am24.packmybag.data.game.TradeSide
import com.am24.packmybag.ui.theme.buttonGreen
import com.am24.packmybag.ui.theme.buttonRed
import com.am24.packmybag.ui.theme.buttonTextGreen
import com.am24.packmybag.ui.theme.buttonTextRed
import java.math.BigDecimal
import java.text.DecimalFormatSymbols
import java.text.NumberFormat

@Composable
internal fun TradeDialog(
    asset: MarketAsset,
    side: TradeSide,
    cash: BigDecimal,
    held: BigDecimal,
    onDismiss: () -> Unit,
    onConfirm: (BigDecimal) -> Unit,
) {
    var input by rememberSaveable { mutableStateOf("") }
    val separator = DecimalFormatSymbols.getInstance(LocalConfiguration.current.locales[0]).decimalSeparator
    val quantity = tradeQuantity(input, separator)
    val estimate = quantity?.let { tradeAmounts(asset.priceUsd, it) }
    val buying = side == TradeSide.BUY
    val maximum = remember(side, asset.priceUsd, cash, held) {
        if (buying) maxBuyQuantity(asset.priceUsd, cash) else held
    }
    val valid = quantity != null && estimate?.isAllowed(side, quantity, cash, held) == true
    val action = if (buying) R.string.market_buy else R.string.market_sell
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = gameSurface,
        shape = gameShape,
        title = {
            GameSection(stringResource(
                if (buying) R.string.trade_buy_ticker else R.string.trade_sell_ticker, asset.ticker,
            ))
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (buying) GameMetric(R.string.game_cash, usd(cash))
                else GameMetric(R.string.trade_available_quantity, quantityText(held))
                OutlinedTextField(
                    value = input,
                    modifier = Modifier.fillMaxWidth(),
                    shape = gameShape,
                    onValueChange = { if (it.length <= 64) input = it },
                    label = { Text(stringResource(R.string.market_quantity)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = input.isNotBlank() && !valid,
                    supportingText = {
                        val hint = when {
                            input.isNotBlank() && quantity == null -> R.string.trade_quantity_precision
                            estimate != null && !valid && buying && estimate.gross < BigDecimal.ONE ->
                                R.string.trade_minimum
                            estimate != null && !valid && buying -> R.string.trade_insufficient_cash
                            quantity != null && quantity > held && !buying -> R.string.trade_insufficient_holdings
                            estimate != null && !valid && !buying -> R.string.trade_full_liquidation
                            buying -> R.string.trade_minimum
                            else -> null
                        }
                        if (hint != null) Text(stringResource(hint))
                    },
                )
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    for (percentage in listOf(25, 50, 75, 100)) {
                        val shares = quantityAtPercent(maximum, percentage)
                        TextButton(
                            onClick = { input = shares.stripTrailingZeros().toPlainString().replace('.', separator) },
                            enabled = shares.signum() > 0 &&
                                tradeAmounts(asset.priceUsd, shares).isAllowed(side, shares, cash, held),
                        ) {
                            Text(if (percentage == 100) stringResource(R.string.trade_max)
                            else percent(percentage.toBigDecimal()))
                        }
                    }
                }
                val unavailable = stringResource(R.string.trade_no_estimate)
                GameMetric(R.string.trade_gross, estimate?.let { usd(it.gross) } ?: unavailable)
                GameMetric(R.string.trade_fee, estimate?.let { usd(it.fee) } ?: unavailable)
                GameMetric(
                    if (buying) R.string.trade_total_cost else R.string.trade_proceeds,
                    estimate?.let { usd(it.total(side)) } ?: unavailable,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { quantity?.let(onConfirm) },
                enabled = valid,
                shape = gameShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (buying) buttonGreen else buttonRed,
                    contentColor = if (buying) buttonTextGreen else buttonTextRed,
                ),
            ) { Text(stringResource(action)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.trade_cancel)) } },
    )
}

@Composable
internal fun quantityText(quantity: BigDecimal): String =
    NumberFormat.getNumberInstance(LocalConfiguration.current.locales[0]).apply {
        maximumFractionDigits = 6
    }.format(quantity)

@Composable
internal fun signedUsd(value: BigDecimal): String = if (value.signum() > 0) "+${usd(value)}" else usd(value)

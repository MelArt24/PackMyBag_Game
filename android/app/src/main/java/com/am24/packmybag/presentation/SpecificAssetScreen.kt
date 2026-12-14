package com.am24.packmybag.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.am24.packmybag.R
import com.am24.packmybag.data.trading.TradeSide
import com.am24.packmybag.data.trading.TradeState
import com.am24.packmybag.domain.CatalogAsset
import com.am24.packmybag.presentation.elements.DollarLoadingIndicator
import com.am24.packmybag.ui.theme.CodaFontFamily
import com.am24.packmybag.ui.theme.buttonGreen
import com.am24.packmybag.ui.theme.buttonRed
import com.am24.packmybag.ui.theme.buttonTextGreen
import com.am24.packmybag.ui.theme.buttonTextRed
import com.am24.packmybag.ui.theme.lightBlue
import java.math.BigDecimal

@Composable
internal fun SpecificAssetScreen(
    state: AssetLoad<CatalogAsset?>,
    assetId: String,
    cashBalance: BigDecimal?,
    trade: TradeState?,
    portfolio: PortfolioUiState,
    onRefreshHoldings: () -> Unit,
    onSubmitTrade: (CatalogAsset, TradeSide, String) -> Boolean,
    onRetryTrade: () -> Unit,
    onDismissTrade: (String) -> Unit,
    onRetry: () -> Unit,
    onNavigateBack: () -> Unit,
    priceHistory: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    currentPriceUsd: BigDecimal? = null,
) {
    val asset = (state as? AssetLoad.Ready)?.value
    var tradeSide by rememberSaveable { mutableStateOf<TradeSide?>(null) }
    val tradeBlocked = trade?.blocksNewTrade == true
    Column(modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onNavigateBack) {
                    Icon(
                        painterResource(R.drawable.ic_chevron_right),
                        contentDescription = stringResource(R.string.asset_back),
                        tint = lightBlue,
                        modifier = Modifier.rotate(180f)
                    )
                }
                Text(
                    stringResource(R.string.asset_details),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            when (state) {
                AssetLoad.Loading -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    DollarLoadingIndicator()
                }
                is AssetLoad.Failed -> AssetLoadError(state.problem, onRetry)
                is AssetLoad.Ready -> {
                    if (state.value == null) {
                        Text(stringResource(R.string.asset_catalog_not_found))
                    } else {
                        AssetHeader(state.value, currentPriceUsd)
                        priceHistory()
                        AssetMetadataCard(state.value)
                    }
                }
            }
            if (trade != null && (trade.request.assetId == assetId || tradeBlocked)) {
                TradeFeedback(trade, onRetryTrade, { onDismissTrade(trade.request.clientRequestId) })
            }
        }
        if (asset != null) AssetTradeBar(enabled = currentPriceUsd?.signum() == 1 && !tradeBlocked, onTrade = {
            tradeSide = it
            if (it == TradeSide.SELL) onRefreshHoldings()
        })
    }
    val side = tradeSide
    if (asset != null && side != null) {
        TradeDialog(
            asset, currentPriceUsd, side, cashBalance, tradeBlocked, portfolio, onRefreshHoldings,
            onDismiss = { tradeSide = null },
            onConfirm = { input ->
                if (onSubmitTrade(asset, side, input)) tradeSide = null
            },
        )
    }
}

@Composable
private fun AssetHeader(asset: CatalogAsset, currentPriceUsd: BigDecimal?) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text(asset.ticker, fontFamily = CodaFontFamily, fontSize = 32.sp)
                Text(
                    asset.name,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Box(
                Modifier.size(56.dp).background(lightBlue.copy(alpha = 0.12f), RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(asset.ticker.take(2), color = lightBlue, fontWeight = FontWeight.Bold)
            }
        }
        currentPriceUsd?.let { Text(formatUsd(it), fontSize = 36.sp, fontWeight = FontWeight.SemiBold) }
    }
}

@Composable
private fun AssetMetadataCard(asset: CatalogAsset) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.asset_catalog_metadata), fontFamily = CodaFontFamily, fontSize = 20.sp)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1B1F26)),
            border = BorderStroke(1.dp, Color(0xFF303640))
        ) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    MetadataField(R.string.asset_market_code, asset.marketCode, Modifier.weight(1f))
                    MetadataField(R.string.asset_quote_currency, asset.quoteCurrency, Modifier.weight(1f))
                }
                HorizontalDivider(color = Color(0xFF303640))
                Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    MetadataField(R.string.asset_unit, asset.unit, Modifier.weight(1f))
                    MetadataField(R.string.asset_quantity_step, asset.quantityStep.toPlainString(), Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun MetadataField(label: Int, value: String, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun AssetTradeBar(enabled: Boolean, onTrade: (TradeSide) -> Unit) {
    Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
        HorizontalDivider(color = Color(0xFF303640))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { onTrade(TradeSide.BUY) },
                enabled = enabled,
                modifier = Modifier.weight(1f).height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = buttonGreen, contentColor = buttonTextGreen)
            ) {
                Text(stringResource(R.string.asset_buy), fontWeight = FontWeight.SemiBold)
            }
            Button(
                onClick = { onTrade(TradeSide.SELL) },
                enabled = enabled,
                modifier = Modifier.weight(1f).height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = buttonRed, contentColor = buttonTextRed)
            ) {
                Text(stringResource(R.string.asset_sell), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

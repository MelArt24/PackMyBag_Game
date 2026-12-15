package com.am24.packmybag.presentation.game

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.am24.packmybag.R
import com.am24.packmybag.presentation.elements.GameIcon
import com.am24.packmybag.presentation.elements.GameSection
import com.am24.packmybag.presentation.elements.GameTitle
import com.am24.packmybag.presentation.elements.gameDivider
import com.am24.packmybag.presentation.elements.gameShape
import com.am24.packmybag.presentation.elements.gameSurface
import com.am24.packmybag.data.game.*
import com.am24.packmybag.presentation.history.HistoricalLineChart
import com.am24.packmybag.presentation.history.HistoryPeriod
import com.am24.packmybag.ui.theme.lightBlue
import com.am24.packmybag.ui.theme.buttonGreen
import com.am24.packmybag.ui.theme.buttonRed
import com.am24.packmybag.ui.theme.buttonTextGreen
import com.am24.packmybag.ui.theme.buttonTextRed
import java.math.BigDecimal

@Composable
internal fun AssetsScreen(
    session: String,
    gameId: String,
    revision: Int,
    repository: GameRepository,
    onAsset: (String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var sector by rememberSaveable { mutableStateOf<String?>(null) }
    GameDataPage(revision, { repository.market(session, gameId) }) { assets ->
        GameTitle(stringResource(R.string.game_market))
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.market_search)) },
        )
        val sectors = assets.map { it.sector }.distinct().sorted()
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(sector == null, { sector = null }, { Text(stringResource(R.string.market_all_sectors)) })
            sectors.forEach { value ->
                FilterChip(sector == value, { sector = value }, { Text(marketLabel(value)) })
            }
        }
        val term = query.trim()
        val visible = assets.filter {
            (sector == null || it.sector == sector) &&
                (it.ticker.contains(term, ignoreCase = true) || it.name.contains(term, ignoreCase = true))
        }
        if (visible.isEmpty()) Text(stringResource(R.string.market_no_matches))
        visible.forEach { asset ->
            MarketAssetRow(asset) { onAsset(asset.assetId) }
        }
    }
}

@Composable
private fun MarketAssetRow(asset: MarketAsset, onClick: () -> Unit) {
    Card(onClick, Modifier.fillMaxWidth(), shape = gameShape,
        colors = CardDefaults.cardColors(containerColor = gameSurface)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GameIcon(R.drawable.ic_stocks, lightBlue)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(asset.ticker, style = MaterialTheme.typography.titleMedium)
                Text(asset.name, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
                Text(marketLabel(asset.sector), style = MaterialTheme.typography.labelSmall)
                Text(stringResource(R.string.game_metric, stringResource(R.string.market_risk),
                    marketLabel(asset.riskLevel)), style = MaterialTheme.typography.labelSmall)
                if (asset.status != "ACTIVE") {
                    Text(marketLabel(asset.status), color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelSmall)
                }
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(usd(asset.priceUsd), style = MaterialTheme.typography.titleMedium)
                Text(assetChange(asset), color = changeColor(asset.changeUsd),
                    style = MaterialTheme.typography.bodySmall)
            }
            Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(16.dp))
        }
    }
}

private data class AssetDetails(val asset: MarketAsset?, val history: List<PricePoint>, val archived: Portfolio?)

@Composable
internal fun SpecificAssetScreen(
    session: String,
    state: GameUiState,
    game: Game,
    assetId: String,
    repository: GameRepository,
    onTrade: (String, Int, String, TradeSide, BigDecimal) -> Boolean,
) {
    var period by rememberSaveable { mutableStateOf(HistoryPeriod.All) }
    GameDataContent(state.revision, {
        val asset = repository.market(session, game.id).firstOrNull { it.assetId == assetId }
        if (asset == null) AssetDetails(null, emptyList(), null)
        else {
            val history = repository.priceHistory(session, game.id, assetId)
            val archived = if (state.result != null) repository.portfolio(session, game.id) else null
            val close = history.maxByOrNull { it.day }
            if (close == null || close.priceUsd.compareTo(asset.priceUsd) != 0 ||
                (state.result == null && close.day != game.currentDay - 1)
            ) throw GameApiException(409, "STALE_GAME_STATE")
            AssetDetails(asset, history, archived)
        }
    }) { details ->
        val asset = details.asset
        if (asset == null) {
            GamePage { Text(stringResource(R.string.market_asset_missing)) }
        } else {
            val portfolio = details.archived ?: state.portfolio
            val holding = portfolio?.holdings?.firstOrNull { it.assetId == asset.assetId }
            val cash = portfolio?.cashBalanceUsd
            val held = holding?.quantity ?: BigDecimal.ZERO
            val active = state.result == null && game.status == "ACTIVE" &&
                asset.status == "ACTIVE" && asset.priceUsd.signum() > 0
            val enabled = active && state.canMutate && cash != null
            var side by rememberSaveable(state.revision) { mutableStateOf<TradeSide?>(null) }

            Column(Modifier.fillMaxSize()) {
                GamePage(Modifier.weight(1f)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            GameTitle(asset.ticker)
                            Text(asset.name, style = MaterialTheme.typography.titleMedium)
                        }
                        GameIcon(R.drawable.ic_stocks, lightBlue, Modifier.size(56.dp))
                    }
                    Text(usd(asset.priceUsd), fontSize = 32.sp, lineHeight = 38.sp)
                    Text(assetChange(asset), color = changeColor(asset.changeUsd))
                    HistoricalLineChart(details.history, period) { period = it }
                    Text(asset.description)
                    GamePanel {
                        GameMetric(R.string.game_event_sector, marketLabel(asset.sector))
                        GameMetric(R.string.market_risk, marketLabel(asset.riskLevel))
                        GameMetric(R.string.market_status, marketLabel(asset.status))
                    }
                    if (!active) Text(stringResource(R.string.market_read_only))
                    GamePanel {
                        GameSection(stringResource(R.string.market_position))
                        when {
                            portfolio == null -> Text(stringResource(R.string.game_portfolio_unavailable))
                            holding == null -> Text(stringResource(R.string.market_no_position))
                            else -> {
                                GameMetric(R.string.market_quantity, quantityText(holding.quantity))
                                GameMetric(R.string.market_average_cost, usd(holding.averageCostUsd, 8))
                                GameMetric(R.string.market_value, usd(holding.marketValueUsd))
                                GameMetric(R.string.market_unrealized_pnl, signedUsd(holding.unrealizedPnlUsd))
                            }
                        }
                    }
                }
                HorizontalDivider(color = gameDivider)
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = { side = TradeSide.BUY },
                        enabled = enabled,
                        modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                        shape = gameShape,
                        colors = ButtonDefaults.buttonColors(containerColor = buttonGreen, contentColor = buttonTextGreen),
                    ) { Text(stringResource(R.string.market_buy)) }
                    Button(
                        onClick = { side = TradeSide.SELL },
                        enabled = enabled && held.signum() > 0,
                        modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                        shape = gameShape,
                        colors = ButtonDefaults.buttonColors(containerColor = buttonRed, contentColor = buttonTextRed),
                    ) { Text(stringResource(R.string.market_sell)) }
                }
            }

            val selected = side
            if (selected != null && enabled) {
                TradeDialog(asset, selected, cash, held, onDismiss = { side = null }) { quantity ->
                    if (onTrade(game.id, game.currentDay, asset.assetId, selected, quantity)) side = null
                }
            }
        }
    }
}

@Composable
private fun assetChange(asset: MarketAsset): String {
    val change = signedUsd(asset.changeUsd)
    val rate = asset.changePct
    return if (rate == null) change else stringResource(R.string.market_change_with_percent, change, percent(rate))
}

@Composable
internal fun changeColor(amount: BigDecimal): Color = when (amount.signum()) {
    1 -> buttonGreen
    -1 -> buttonRed
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun marketLabel(value: String): String {
    val label = when (value) {
        "TECHNOLOGY" -> R.string.market_technology
        "ENERGY" -> R.string.market_energy
        "HEALTHCARE" -> R.string.market_healthcare
        "FINANCE" -> R.string.market_finance
        "CONSUMER_GOODS" -> R.string.market_consumer_goods
        "LOW" -> R.string.market_low
        "MEDIUM" -> R.string.market_medium
        "HIGH" -> R.string.market_high
        "ACTIVE" -> R.string.market_active
        "BANKRUPT" -> R.string.market_bankrupt
        else -> return value
    }
    return stringResource(label)
}

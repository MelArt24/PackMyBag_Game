package com.am24.packmybag.presentation.game

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import com.am24.packmybag.presentation.elements.DollarLoadingIndicator
import com.am24.packmybag.ui.theme.buttonGreen
import com.am24.packmybag.ui.theme.buttonRed
import com.am24.packmybag.ui.theme.lightBlue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.am24.packmybag.R
import com.am24.packmybag.presentation.elements.GameSection
import com.am24.packmybag.presentation.elements.GameTitle
import com.am24.packmybag.presentation.elements.gameShape
import com.am24.packmybag.presentation.elements.gameSurface
import com.am24.packmybag.data.game.Holding
import com.am24.packmybag.data.game.PricePoint
import com.am24.packmybag.data.game.TradeSide
import com.am24.packmybag.data.game.Transaction
import com.am24.packmybag.data.game.TransactionPage
import com.am24.packmybag.presentation.history.HistoricalLineChart
import com.am24.packmybag.presentation.history.HistoryPeriod
import java.math.BigDecimal

@Composable
internal fun PortfolioScreen(
    model: PortfolioViewModel,
    revision: Int,
    onAsset: (String) -> Unit,
    onTransactions: () -> Unit,
) {
    var period by rememberSaveable { mutableStateOf(HistoryPeriod.All) }
    RunReadPage(model, revision, R.string.game_portfolio) { (portfolio, history) ->
        PortfolioAllocation(portfolio)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GameMetric(R.string.game_cash, usd(portfolio.cashBalanceUsd))
            GameMetric(R.string.game_stocks_value, usd(portfolio.holdingsValueUsd))
            GameMetric(R.string.game_locked_capital, usd(portfolio.lockedCapitalUsd))
            GameMetric(R.string.game_total_return, stringResource(
                R.string.market_change_with_percent, signedUsd(portfolio.totalPnlUsd), percent(portfolio.totalPnlPct),
            ))
            GameMetric(R.string.portfolio_stock_pnl, usd(portfolio.realizedPnlUsd + portfolio.unrealizedPnlUsd))
            GameMetric(R.string.portfolio_realized_pnl, usd(portfolio.realizedPnlUsd))
            GameMetric(R.string.market_unrealized_pnl, usd(portfolio.unrealizedPnlUsd))
        }
        val points = remember(history) { history.points.map { PricePoint(it.gameDay, it.equityUsd) } }
        HistoricalLineChart(
            points, period,
            title = R.string.portfolio_history,
            emptyMessage = R.string.portfolio_empty_history,
        ) { period = it }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            GameSection(stringResource(R.string.portfolio_holdings), Modifier.weight(1f))
            TextButton(onClick = onTransactions) { Text(stringResource(R.string.game_transactions), color = lightBlue) }
        }
        if (portfolio.holdings.isEmpty()) Text(stringResource(R.string.portfolio_no_holdings))
        portfolio.holdings.forEach { holding ->
            HoldingRow(holding) { onAsset(holding.assetId) }
        }
    }
}

@Composable
internal fun HoldingRow(holding: Holding, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth(),
        shape = gameShape, colors = CardDefaults.cardColors(containerColor = gameSurface)) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(holding.ticker, style = MaterialTheme.typography.titleMedium)
                Text(holding.name, style = MaterialTheme.typography.bodySmall)
                GameMetric(R.string.market_quantity, quantityText(holding.quantity))
            }
            val bankrupt = holding.status == "BANKRUPT"
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (bankrupt) Text(stringResource(R.string.market_bankrupt), color = MaterialTheme.colorScheme.error)
                Text(usd(if (bankrupt) BigDecimal.ZERO else holding.marketValueUsd))
                Text(signedUsd(holding.unrealizedPnlUsd), color = changeColor(holding.unrealizedPnlUsd))
            }
            Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(16.dp))
        }
    }
}

@Composable
internal fun TransactionsScreen(
    revision: Int,
    load: suspend (offset: Int) -> TransactionPage,
) {
    var offset by rememberSaveable(revision) { mutableIntStateOf(0) }
    key(offset) {
        GameDataPage(revision, { load(offset) }) { page ->
            GameTitle(stringResource(R.string.game_transactions))
            if (page.transactions.isEmpty()) Text(stringResource(R.string.transactions_empty))
            page.transactions.forEach { transaction ->
                GamePanel {
                    val buy = transaction.side == TradeSide.BUY
                    val side = stringResource(if (buy) R.string.market_buy else R.string.market_sell)
                    Text(stringResource(R.string.transactions_trade, side, transaction.ticker, transaction.name),
                        style = MaterialTheme.typography.titleMedium,
                        color = if (buy) buttonGreen else buttonRed)
                    Text(stringResource(R.string.game_event_day, transaction.gameDay))
                    GameMetric(R.string.market_quantity, quantityText(transaction.quantity))
                    GameMetric(R.string.transactions_execution_price, usd(transaction.unitPriceUsd))
                    GameMetric(R.string.transactions_commission, usd(transaction.feeUsd))
                    GameMetric(
                        if (buy) R.string.transactions_total_paid else R.string.transactions_total_received,
                        usd(transaction.netAmountUsd()),
                    )
                    transaction.realizedPnlUsd?.let { GameMetric(R.string.portfolio_realized_pnl, usd(it)) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (page.offset > 0) TextButton(onClick = { offset = (page.offset - page.limit).coerceAtLeast(0) }) {
                    Text(stringResource(R.string.transactions_previous))
                }
                if (page.transactions.size == page.limit) TextButton(onClick = { offset = page.offset + page.limit }) {
                    Text(stringResource(R.string.transactions_next))
                }
            }
        }
    }
}

internal fun Transaction.netAmountUsd(): BigDecimal = when (side) {
    TradeSide.BUY -> grossAmountUsd + feeUsd
    TradeSide.SELL -> grossAmountUsd - feeUsd
}

@Composable
internal fun <T : Any> RunReadPage(
    model: RunReadViewModel<T>,
    revision: Int,
    title: Int,
    content: @Composable (T) -> Unit,
) {
    val read by model.read.collectAsStateWithLifecycle()
    LaunchedEffect(model, revision) { model.load(revision) }
    GamePage {
        GameTitle(stringResource(title))
        val current = read?.takeIf { it.revision == revision }
        val data = current?.data
        when {
            data != null -> content(data)
            current?.failed == true -> {
                Text(stringResource(R.string.market_load_failed))
                TextButton(onClick = { model.load(revision, retry = true) }) { Text(stringResource(R.string.market_retry)) }
            }
            else -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                DollarLoadingIndicator()
            }
        }
    }
}

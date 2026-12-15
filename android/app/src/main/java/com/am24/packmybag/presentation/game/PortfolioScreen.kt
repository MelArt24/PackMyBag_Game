package com.am24.packmybag.presentation.game

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.am24.packmybag.R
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
        GamePanel {
            GameMetric(R.string.game_equity, usd(portfolio.equityUsd))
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
        Text(stringResource(R.string.portfolio_holdings), style = MaterialTheme.typography.titleMedium)
        if (portfolio.holdings.isEmpty()) Text(stringResource(R.string.portfolio_no_holdings))
        portfolio.holdings.forEach { holding ->
            Card(
                modifier = Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.portfolio_open_asset)) {
                    onAsset(holding.assetId)
                },
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.game_startup_outcome, holding.ticker, holding.name),
                        style = MaterialTheme.typography.titleMedium)
                    val bankrupt = holding.status == "BANKRUPT"
                    if (bankrupt) Text(stringResource(R.string.market_bankrupt), color = MaterialTheme.colorScheme.error)
                    GameMetric(R.string.market_quantity, quantityText(holding.quantity))
                    GameMetric(R.string.market_value, usd(if (bankrupt) BigDecimal.ZERO else holding.marketValueUsd))
                    GameMetric(R.string.market_unrealized_pnl, usd(holding.unrealizedPnlUsd))
                }
            }
        }
        TextButton(onClick = onTransactions) { Text(stringResource(R.string.game_transactions)) }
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
            Text(stringResource(R.string.game_transactions), style = MaterialTheme.typography.headlineSmall)
            if (page.transactions.isEmpty()) Text(stringResource(R.string.transactions_empty))
            page.transactions.forEach { transaction ->
                GamePanel {
                    val buy = transaction.side == TradeSide.BUY
                    val side = stringResource(if (buy) R.string.market_buy else R.string.market_sell)
                    Text(stringResource(R.string.transactions_trade, side, transaction.ticker, transaction.name),
                        style = MaterialTheme.typography.titleMedium)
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
        Text(stringResource(title), style = MaterialTheme.typography.headlineSmall)
        val current = read?.takeIf { it.revision == revision }
        val data = current?.data
        when {
            data != null -> content(data)
            current?.failed == true -> {
                Text(stringResource(R.string.market_load_failed))
                TextButton(onClick = { model.load(revision, retry = true) }) { Text(stringResource(R.string.market_retry)) }
            }
            else -> CircularProgressIndicator()
        }
    }
}

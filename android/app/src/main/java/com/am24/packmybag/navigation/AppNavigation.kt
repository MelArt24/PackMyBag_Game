package com.am24.packmybag.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.res.stringResource
import com.am24.packmybag.R
import com.am24.packmybag.presentation.progression.ProgressionUiState
import com.am24.packmybag.presentation.progression.ProgressionViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavHostController
import androidx.navigation.toRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.am24.packmybag.domain.AssetCatalogRepository
import com.am24.packmybag.domain.PortfolioProblem
import com.am24.packmybag.domain.AssetPeriod
import com.am24.packmybag.domain.PortfolioPeriod
import com.am24.packmybag.presentation.history.AssetHistoryKey
import com.am24.packmybag.presentation.history.PortfolioHistoryKey
import com.am24.packmybag.presentation.history.HistoricalLineChart
import com.am24.packmybag.presentation.history.kyivDate
import com.am24.packmybag.presentation.history.toChart
import java.time.Instant
import com.am24.packmybag.presentation.AssetDetailsViewModel
import com.am24.packmybag.presentation.SpecificAssetScreen
import com.am24.packmybag.presentation.MainScreen
import com.am24.packmybag.presentation.MilestonesScreen
import com.am24.packmybag.presentation.PortfolioScreen
import com.am24.packmybag.presentation.PortfolioScope
import com.am24.packmybag.presentation.PortfolioUiState
import com.am24.packmybag.presentation.HistoryUiState
import com.am24.packmybag.presentation.InvestmentState
import com.am24.packmybag.presentation.TransactionHistoryScreen
import com.am24.packmybag.presentation.ProfileScreen
import com.am24.packmybag.presentation.SettingsScreen
import com.am24.packmybag.presentation.TradingViewModel
import com.am24.packmybag.presentation.auth.AuthUiState
import java.util.UUID
import java.math.BigDecimal
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.serialization.Serializable

@Serializable
object Main

@Serializable
data class SpecificAsset(val id: String)

@Serializable
object Portfolio

@Serializable
object TransactionHistory

@Serializable
object Registration

@Serializable
object SignIn

@Serializable
object Milestones

@Serializable
object Profile

@Serializable
object Settings

@Composable
internal fun AppNavigation(
    navController: NavHostController,
    owner: PortfolioScope,
    session: StateFlow<String?>,
    catalog: AssetCatalogRepository,
    trading: TradingViewModel,
    investments: InvestmentState,
    cashBalance: BigDecimal,
    onNavigate: (Any) -> Unit,
    authState: AuthUiState,
    onSignOut: () -> Unit,
    progression: ProgressionViewModel,
    modifier: Modifier = Modifier,
) {
    val profileAuthState by rememberUpdatedState(authState)
    val currentCashBalance by rememberUpdatedState(cashBalance)
    val sessionId = owner.sessionId
    val investmentState by investments.state.collectAsStateWithLifecycle()
    val progressionState by progression.state.collectAsStateWithLifecycle()
    val accountProgression by rememberUpdatedState(
        progressionState.takeIf { it.sessionId == sessionId } ?: ProgressionUiState()
    )

    NavHost(
        navController = navController,
        startDestination = Main,
        modifier = modifier,
    ) {
        composable<Main> {
            val portfolio = investmentState.takeIf { it.owner == owner }?.portfolio ?: PortfolioUiState()
            LaunchedEffect(owner) { investments.refreshPortfolio(owner) }
            MainScreen(
                state = portfolio,
                onNavigateToPortfolio = { onNavigate(Portfolio) },
                onNavigateToAsset = { navController.navigate(SpecificAsset(it)) },
            )
        }
        composable<SpecificAsset> { backStackEntry ->
            val route = backStackEntry.toRoute<SpecificAsset>()
            val model = viewModel<AssetDetailsViewModel>(factory = viewModelFactory {
                initializer { AssetDetailsViewModel(sessionId, session, UUID.fromString(route.id), catalog) }
            })
            val state by model.state.collectAsStateWithLifecycle()
            val trade by trading.state.collectAsStateWithLifecycle()
            val portfolio = investmentState.takeIf { it.owner == owner }?.portfolio ?: PortfolioUiState()
            var period by rememberSaveable(route.id) { mutableStateOf(AssetPeriod.DAY) }
            val request = AssetHistoryKey(owner, route.id, period)
            val chartState by investments.assetChart.state.collectAsStateWithLifecycle()
            val chart = chartState.forKey(request)
            val chartData = remember(chart.data) { chart.data?.toChart() }
            LaunchedEffect(backStackEntry, request) {
                backStackEntry.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    investments.syncOwner()
                    investments.assetChart.refresh(request)
                }
            }
            SpecificAssetScreen(
                priceHistory = {
                    HistoricalLineChart(
                        title = "Price history",
                        periods = AssetPeriod.entries,
                        selected = period,
                        periodLabel = { it.wire },
                        onSelect = { period = it },
                        data = chartData,
                        loading = chart.loading,
                        problem = chart.problem,
                        retryAt = chart.retryAt,
                        onRefresh = { investments.assetChart.refresh(request) },
                    )
                },
                state = state,
                assetId = route.id,
                cashBalance = when {
                    portfolio.missing || portfolio.problem == PortfolioProblem.SimulationChanged -> null
                    portfolio.needsRefresh -> currentCashBalance
                    else -> portfolio.portfolio?.cashBalanceUsd ?: currentCashBalance
                },
                trade = trade?.takeIf { it.sessionId == sessionId &&
                    (it.request.simulationId == owner.simulationId || it.blocksNewTrade) },
                portfolio = portfolio,
                onRefreshHoldings = { investments.refreshPortfolio(owner) },
                onSubmitTrade = { asset, side, quantity -> trading.submit(sessionId, asset, side, quantity) },
                onRetryTrade = { trading.retry(sessionId) },
                onDismissTrade = { trading.dismiss(sessionId, it) },
                onRetry = model::retry,
                onNavigateBack = { navController.popBackStack() }
            )
        }
        composable<Portfolio> { entry ->
            val portfolio = investmentState.takeIf { it.owner == owner }?.portfolio ?: PortfolioUiState()
            LaunchedEffect(entry, owner) {
                entry.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    while (isActive) {
                        investments.refreshPortfolio(owner)
                        delay(30_000)
                    }
                }
            }
            var period by rememberSaveable { mutableStateOf(PortfolioPeriod.WEEK) }
            val request = PortfolioHistoryKey(owner, period)
            val chartState by investments.portfolioChart.state.collectAsStateWithLifecycle()
            val chart = chartState.forKey(request)
            LaunchedEffect(entry, request) {
                entry.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    investments.syncOwner()
                    var date = Instant.now().kyivDate()
                    investments.portfolioChart.refresh(request)
                    while (isActive) {
                        delay(30_000)
                        val currentDate = Instant.now().kyivDate()
                        if (currentDate != date) {
                            date = currentDate
                            investments.portfolioChart.refresh(request, invalidate = true)
                        }
                    }
                }
            }
            PortfolioScreen(
                performanceHistory = {
                    if (!portfolio.missing && portfolio.problem != PortfolioProblem.SimulationChanged) {
                        HistoricalLineChart(
                            title = "Portfolio performance",
                            periods = PortfolioPeriod.entries,
                            selected = period,
                            periodLabel = { it.wire },
                            onSelect = { period = it },
                            data = remember(chart.data) { chart.data?.toChart() },
                            loading = chart.loading,
                            problem = chart.problem,
                            retryAt = chart.retryAt,
                            onRefresh = { investments.portfolioChart.refresh(request) },
                        )
                    }
                },
                state = portfolio,
                onRefresh = {
                    investments.refreshPortfolio(owner)
                    investments.portfolioChart.refresh(request)
                },
                onHistory = { navController.navigate(TransactionHistory) { launchSingleTop = true } },
                onNavigateToAsset = { navController.navigate(SpecificAsset(it)) },
            )
        }
        composable<TransactionHistory> {
            val history = investmentState.takeIf { it.owner == owner }?.history ?: HistoryUiState()
            LaunchedEffect(owner) { investments.refreshHistory(owner) }
            TransactionHistoryScreen(
                state = history,
                onBack = { navController.popBackStack() },
                onRefresh = { investments.refreshHistory(owner) },
                onLoadNextPage = { investments.loadNextPage(owner) },
            )
        }
        composable<Milestones> {
            LaunchedEffect(sessionId) { progression.refreshIfNeeded(sessionId) }
            MilestonesScreen(accountProgression, onRefresh = { progression.refresh(sessionId) })
        }
        composable<Profile> { entry ->
            val portfolio = investmentState.takeIf { it.owner == owner }?.portfolio ?: PortfolioUiState()
            var period by rememberSaveable { mutableStateOf(PortfolioPeriod.WEEK) }
            val request = PortfolioHistoryKey(owner, period)
            val chartState by investments.portfolioChart.state.collectAsStateWithLifecycle()
            val chart = chartState.forKey(request)
            LaunchedEffect(sessionId) { progression.refreshIfNeeded(sessionId) }
            LaunchedEffect(entry, request) {
                entry.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    investments.refreshPortfolio(owner)
                    investments.portfolioChart.refresh(request)
                }
            }
            ProfileScreen(
                onNavigateToSettings = { navController.navigate(Settings) },
                onExit = onSignOut,
                authState = profileAuthState,
                progression = accountProgression,
                portfolio = portfolio,
                onRefreshProgression = { progression.refresh(sessionId) },
                onRefreshPortfolio = {
                    investments.refreshPortfolio(owner)
                    investments.portfolioChart.refresh(request)
                },
                history = {
                    HistoricalLineChart(
                        title = stringResource(R.string.profile_history),
                        periods = PortfolioPeriod.entries,
                        selected = period,
                        periodLabel = { it.wire },
                        onSelect = { period = it },
                        data = remember(chart.data) { chart.data?.toChart() },
                        loading = chart.loading,
                        problem = chart.problem,
                        retryAt = chart.retryAt,
                        onRefresh = { investments.portfolioChart.refresh(request) },
                    )
                },
            )
        }
        composable<Settings> {
            SettingsScreen(onNavigateBack = { navController.popBackStack() })
        }
    }
}

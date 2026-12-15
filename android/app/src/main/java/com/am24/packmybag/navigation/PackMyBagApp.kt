package com.am24.packmybag.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.*
import androidx.navigation.toRoute
import com.am24.packmybag.data.game.TradeSide
import com.am24.packmybag.domain.SessionStatus
import com.am24.packmybag.presentation.MilestonesScreen
import com.am24.packmybag.presentation.ProfileScreen
import com.am24.packmybag.presentation.SettingsScreen
import com.am24.packmybag.presentation.auth.*
import com.am24.packmybag.presentation.elements.DollarLoadingIndicator
import com.am24.packmybag.presentation.game.*
import com.am24.packmybag.presentation.progression.ProgressionViewModel
import com.am24.packmybag.presentation.progression.ProgressionUiState
import kotlinx.serialization.Serializable

@Serializable private data object SignIn
@Serializable private data object Registration
@Serializable private data object StartGame
@Serializable private data object Home
@Serializable private data object Market
@Serializable private data class Asset(val id: String)
@Serializable private data object Portfolio
@Serializable private data object Ventures
@Serializable private data object Transactions
@Serializable private data object Milestones
@Serializable private data object Profile
@Serializable private data object Settings
@Serializable private data object Result

@Composable
internal fun PackMyBagApp(auth: AuthViewModel, game: GameViewModel, progression: ProgressionViewModel) {
    val session by auth.session.collectAsStateWithLifecycle()
    val authState by auth.ui.collectAsStateWithLifecycle()
    val gameSession by game.session.collectAsStateWithLifecycle()
    val current by game.state.collectAsStateWithLifecycle()

    when (session) {
        SessionStatus.Checking -> Loading()
        SessionStatus.SignedOut -> AuthNavigation(auth, authState)
        SessionStatus.SignedIn -> {
            val id = gameSession
            if (id == null || current.sessionId != id) Loading()
            else key(id, current.game?.id, current.result != null) {
                if (current.game == null && !current.synchronized) {
                    Scaffold { padding ->
                        GamePage(Modifier.padding(padding)) {
                            if (current.busy) DollarLoadingIndicator()
                            current.error?.let { Text(it) }
                            Button(onClick = game::refresh, enabled = !current.busy) { Text("Retry") }
                            Button(onClick = auth::signOut, enabled = !authState.busy) { Text("Sign out") }
                        }
                    }
                } else {
                    GameNavigation(game, current, id, progression, authState, auth::signOut)
                }
            }
        }
    }
    if (authState.busy) {
        Dialog(onDismissRequest = {}, properties = DialogProperties(false, false)) {
            DollarLoadingIndicator()
        }
    }
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { DollarLoadingIndicator() }
}

@Composable
private fun GameNavigation(
    game: GameViewModel,
    current: GameUiState,
    session: String,
    progression: ProgressionViewModel,
    auth: AuthUiState,
    signOut: () -> Unit,
) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val account by progression.state.collectAsStateWithLifecycle()
    val state by rememberUpdatedState(current)
    val latestAuth by rememberUpdatedState(auth)
    val gameId = state.game?.id
    val start = when {
        state.result != null -> Result
        gameId != null -> Home
        else -> StartGame
    }
    val data = game.repository
    val canMutate by rememberUpdatedState(state.synchronized && !state.busy && !state.retryPending && state.result == null)

    Scaffold { padding ->
        Column(Modifier.padding(padding)) {
            if (nav.previousBackStackEntry != null && entry?.destination?.hasRoute<Settings>() == false) {
                TextButton(onClick = { nav.popBackStack() }) { Text("Back") }
            }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let { Text(it, Modifier.padding(horizontal = 16.dp)) }
            if (state.retryPending) {
                TextButton(onClick = game::retryMutation, enabled = !state.busy) { Text("Retry same request") }
            } else if (!state.synchronized || state.error != null) {
                TextButton(onClick = game::refresh, enabled = !state.busy) { Text("Refresh game") }
            }
            NavHost(nav, startDestination = start, modifier = Modifier.weight(1f)) {
                composable<StartGame> {
                    StartGameScreen(state.synchronized && !state.busy, game::create, { nav.navigate(Profile) })
                }
                composable<Home> {
                    GamePage {
                        state.game?.let {
                            Text("Day ${it.currentDay} / ${it.maxDays}", style = MaterialTheme.typography.headlineMedium)
                            Text("${it.difficulty} · ${it.marketTrend}")
                            Text("Cash ${it.cashBalanceUsd.toPlainString()} USD")
                        }
                        Button(onClick = game::nextDay, enabled = canMutate) { Text("Next Day") }
                        TextButton(onClick = game::refresh, enabled = !state.busy) { Text("Refresh") }
                        listOf(
                            "Market" to Market, "Portfolio" to Portfolio, "Ventures" to Ventures,
                            "Transactions" to Transactions, "Milestones" to Milestones, "Profile" to Profile,
                        ).forEach { (label, route) ->
                            TextButton(onClick = { nav.navigate(route) }) { Text(label) }
                        }
                    }
                }
                composable<Market> {
                    if (gameId != null) GameDataPage(state.revision, { data.market(session, gameId) }) { assets ->
                        assets.forEach { asset ->
                            TextButton(onClick = { nav.navigate(Asset(asset.assetId)) }) {
                                Text("${asset.ticker} · ${asset.priceUsd.toPlainString()} USD")
                            }
                        }
                    }
                }
                composable<Asset> { entry ->
                    val assetId = entry.toRoute<Asset>().id
                    if (gameId != null) GameDataPage(
                        state.revision,
                        { data.market(session, gameId).firstOrNull { it.assetId == assetId } to
                            data.priceHistory(session, gameId, assetId) },
                    ) { (asset, history) ->
                        if (asset != null) {
                            Text(asset.name, style = MaterialTheme.typography.headlineSmall)
                            Text("${asset.sector} · ${asset.riskLevel} · ${asset.status}")
                            Text(asset.description)
                            Text("${asset.priceUsd.toPlainString()} USD")
                            if (asset.status == "ACTIVE") {
                                DecimalOrder("Quantity", canMutate, "Buy", "Sell") { amount, second ->
                                    game.trade(assetId, if (second) TradeSide.SELL else TradeSide.BUY, amount)
                                }
                            }
                            history.asReversed().forEach { Text("Day ${it.day} · ${it.priceUsd.toPlainString()} USD") }
                        }
                    }
                }
                composable<Portfolio> {
                    if (gameId != null) GameDataPage(
                        state.revision,
                        { data.portfolio(session, gameId) to data.portfolioHistory(session, gameId) },
                    ) { (portfolio, history) ->
                        Text("Portfolio", style = MaterialTheme.typography.headlineSmall)
                        Text("Equity ${portfolio.equityUsd.toPlainString()} USD")
                        Text("Cash ${portfolio.cashBalanceUsd.toPlainString()} USD")
                        Text("Locked capital ${portfolio.lockedCapitalUsd.toPlainString()} USD")
                        portfolio.holdings.forEach {
                            Text("${it.ticker} · ${it.quantity.toPlainString()} · ${it.marketValueUsd.toPlainString()} USD")
                        }
                        TextButton(onClick = { nav.navigate(Transactions) }) { Text("Transactions") }
                        if (history.points.isNotEmpty()) Text("Portfolio snapshots")
                        history.points.asReversed().forEach { Text("Day ${it.gameDay} · ${it.equityUsd.toPlainString()} USD") }
                    }
                }
                composable<Ventures> {
                    if (gameId != null) GameDataPage(state.revision, { data.ventures(session, gameId) }) { ventures ->
                        Text("Ventures", style = MaterialTheme.typography.headlineSmall)
                        val offer = ventures.offer
                        if (offer == null) Text("No open offer") else {
                            Text("${offer.name} · ${offer.category} · through Day ${offer.lastInvestmentDay}")
                            DecimalOrder("USD", canMutate, "Invest") { amount, _ -> game.invest(offer.offerId, amount) }
                        }
                        ventures.active.forEach { Text("${it.name} · matures Day ${it.maturityDay}") }
                        ventures.completed.forEach {
                            Text("${it.investment.name} · ${it.outcome} · ${it.payoutUsd.toPlainString()} USD")
                        }
                    }
                }
                composable<Transactions> {
                    if (gameId != null) {
                        var offset by remember(state.revision) { mutableIntStateOf(0) }
                        key(offset) {
                            GameDataPage(state.revision, { data.transactions(session, gameId, offset = offset) }) { page ->
                                Text("Transactions", style = MaterialTheme.typography.headlineSmall)
                                if (page.transactions.isEmpty()) Text("No transactions on this page")
                                page.transactions.forEach {
                                    Text("Day ${it.gameDay} · ${it.side} ${it.quantity.toPlainString()} ${it.ticker}")
                                }
                                if (offset > 0) TextButton(onClick = { offset -= page.limit }) { Text("Previous page") }
                                if (page.transactions.size == page.limit) {
                                    TextButton(onClick = { offset += page.limit }) { Text("Next page") }
                                }
                            }
                        }
                    }
                }
                composable<Milestones> {
                    MilestonesScreen(
                        account.takeIf { it.sessionId == session } ?: ProgressionUiState(),
                        onRefresh = { progression.refresh(session) },
                    )
                }
                composable<Profile> {
                    ProfileScreen(
                        onNavigateToSettings = { nav.navigate(Settings) },
                        onExit = signOut,
                        authState = latestAuth,
                        progression = account.takeIf { it.sessionId == session } ?: ProgressionUiState(),
                        onRefreshProgression = { progression.refresh(session) },

                    )
                }
                composable<Settings> { SettingsScreen(onNavigateBack = { nav.popBackStack() }) }
                composable<Result> {
                    state.result?.let {
                        GamePage {
                            Text("Game Result", style = MaterialTheme.typography.headlineMedium)
                            Text(it.status)
                            Text("Final equity ${it.finalEquityUsd.toPlainString()} USD")
                            Text("Return ${it.returnPercent.toPlainString()}% · ${it.completedDays} days")
                            Text("Completion XP ${it.completionXp}")
                            Button(onClick = game::create, enabled = state.synchronized && !state.busy && !state.retryPending) {
                                Text("New game")
                            }
                            TextButton(onClick = { nav.navigate(Profile) }) { Text("Profile") }
                        }
                    }
                }
            }
        }
    }
    state.report?.let { DailyReportDialog(it, game::dismissReport) }
}

@Composable
private fun AuthNavigation(
    auth: AuthViewModel,
    authState: AuthUiState
) {
    val navController = rememberNavController()
    val ui by rememberUpdatedState(authState)
    Scaffold { padding ->
        NavHost(
            navController,
            startDestination = SignIn,
            modifier = Modifier.padding(padding)
        ) {
            composable<SignIn> {
                SignInScreen(
                    authState = ui,
                    onSignIn = auth::signIn,
                    onNavigateToRegistrationScreen = {
                        auth.clearFeedback()
                        navController.navigate(Registration)
                    },
                )
            }
            composable<Registration> {
                LaunchedEffect(ui.registrationComplete) {
                    if (ui.registrationComplete) navController.popBackStack()
                }
                BackHandler {
                    if (!ui.busy) {
                        auth.clearFeedback()
                        navController.popBackStack()
                    }
                }
                RegistrationScreen(
                    authState = ui,
                    onSignUp = auth::register,
                    onNavigateToSignInScreen = {
                        auth.clearFeedback()
                        navController.popBackStack()
                    },
                )
            }
        }
    }
}

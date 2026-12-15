package com.am24.packmybag.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.navigation.NavDestination
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.*
import androidx.navigation.toRoute
import com.am24.packmybag.R
import com.am24.packmybag.audio.GameAudioManager
import com.am24.packmybag.domain.SessionStatus
import com.am24.packmybag.presentation.MilestonesScreen
import com.am24.packmybag.presentation.ProfileScreen
import com.am24.packmybag.presentation.SettingsScreen
import com.am24.packmybag.presentation.auth.*
import com.am24.packmybag.presentation.elements.DollarLoadingIndicator
import com.am24.packmybag.presentation.game.*
import com.am24.packmybag.presentation.progression.AchievementNotificationHost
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
internal fun PackMyBagApp(
    auth: AuthViewModel,
    game: GameViewModel,
    progression: ProgressionViewModel,
    audio: GameAudioManager,
) {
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
            else key(id) {
                val progressionState by progression.state.collectAsStateWithLifecycle()
                val account = progressionState.takeIf { it.sessionId == id } ?: ProgressionUiState()
                Box(Modifier.fillMaxSize()) {
                    key(current.game?.id, current.showResult) {
                        GameNavigation(game, current, id, account, { progression.refresh(id) }, authState, auth::signOut, audio)
                    }
                    if (current.report == null && !authState.busy) {
                        AchievementNotificationHost(
                            banner = account.queue.firstOrNull(),
                            onDismiss = { progression.dismiss(id, it) },
                            modifier = Modifier.align(Alignment.TopCenter),
                        )
                    }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GameNavigation(
    game: GameViewModel,
    current: GameUiState,
    session: String,
    account: ProgressionUiState,
    refreshProgression: () -> Unit,
    auth: AuthUiState,
    signOut: () -> Unit,
    audio: GameAudioManager,
) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val latestAccount by rememberUpdatedState(account)
    val state by rememberUpdatedState(current)
    val latestAuth by rememberUpdatedState(auth)
    val gameId = state.game?.id
    val start = when {
        state.showResult -> Result
        gameId != null -> Home
        else -> StartGame
    }
    val data = game.repository

    val destination = entry?.destination
    Scaffold(
        bottomBar = {
            if (gameId != null && destination != null) {
                GameNavigationBar(destination, state.showResult) { route ->
                    nav.navigate(route) {
                        popUpTo(start) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let {
                val message = when (it) {
                    "STALE_DAY" -> stringResource(R.string.game_stale_day)
                    "STALE_GAME_STATE" -> stringResource(R.string.game_stale_state)
                    "ASSET_BANKRUPT" -> stringResource(R.string.trade_bankrupt)
                    "SIMULATION_INACTIVE", "GAME_INACTIVE" -> stringResource(R.string.trade_game_inactive)
                    "MINIMUM_BUY_AMOUNT" -> stringResource(R.string.trade_minimum)
                    "ZERO_GROSS_AMOUNT" -> stringResource(R.string.trade_full_liquidation)
                    "INSUFFICIENT_CASH" -> stringResource(R.string.trade_insufficient_cash)
                    "INSUFFICIENT_HOLDINGS" -> stringResource(R.string.trade_insufficient_holdings)
                    "IDEMPOTENCY_CONFLICT", "REQUEST_ID_REUSED" -> stringResource(R.string.trade_request_conflict)
                    "OFFER_UNAVAILABLE" -> stringResource(R.string.venture_unavailable)
                    "INVESTMENT_LIMIT" -> stringResource(R.string.venture_limit)
                    "INVALID_AMOUNT" -> stringResource(R.string.venture_invalid_amount)
                    "INVALID_QUANTITY", "UNSUPPORTED_PRECISION", "NUMERIC_OVERFLOW" ->
                        stringResource(R.string.trade_amount_invalid)
                    else -> it
                }
                Text(message, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error)
            }
            val canGoBack = nav.previousBackStackEntry != null && destination?.let {
                !it.hasRoute<Settings>() && !it.hasRoute<Market>() && !it.hasRoute<Portfolio>() &&
                    !it.hasRoute<Milestones>() && !it.hasRoute<Profile>()
            } == true
            if (canGoBack || state.retryPending) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (canGoBack) {
                        TextButton(onClick = { nav.popBackStack() }) {
                            Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(20.dp).rotate(180f))
                            Text(stringResource(R.string.game_back))
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (state.retryPending) {
                        TextButton(onClick = game::retryMutation, enabled = !state.busy) {
                            Text(stringResource(R.string.game_retry_request))
                        }
                    }
                }
            }
            var pulling by remember { mutableStateOf(false) }
            LaunchedEffect(state.busy) {
                if (!state.busy) pulling = false
            }
            val canRefresh = !state.busy && !state.retryPending && state.report == null &&
                destination?.hasRoute<Settings>() == false
            fun refresh(): Boolean {
                if (!canRefresh) return false
                pulling = true
                game.refresh()
                return true
            }
            val refreshLabel = stringResource(R.string.game_refresh)
            PullToRefreshBox(
                isRefreshing = pulling && state.busy,
                onRefresh = { refresh() },
                modifier = Modifier.weight(1f).fillMaxWidth().semantics {
                    if (canRefresh) customActions = listOf(CustomAccessibilityAction(refreshLabel, ::refresh))
                },
            ) {
                NavHost(nav, startDestination = start, modifier = Modifier.fillMaxSize()) {
                    composable<StartGame> {
                        StartGameScreen(state.canStart, game::create, { nav.navigate(Profile) })
                    }
                    composable<Home> {
                        HomeScreen(
                            state = state,
                            onNextDay = game::nextDay,
                            onPortfolio = { nav.navigate(Portfolio) },
                            onAsset = { nav.navigate(Asset(it)) },
                            onVentures = { nav.navigate(Ventures) },
                        )
                    }
                    composable<Market> {
                        if (gameId != null) AssetsScreen(session, gameId, state.revision, data) {
                            nav.navigate(Asset(it))
                        }
                    }
                    composable<Asset> { entry ->
                        state.game?.let { selected ->
                            SpecificAssetScreen(session, state, selected, entry.toRoute<Asset>().id, data, game::trade)
                        }
                    }
                    composable<Portfolio> { entry ->
                        if (gameId != null) {
                            val model = remember(entry) {
                                ViewModelProvider(entry, viewModelFactory {
                                    initializer { PortfolioViewModel(game, session, gameId) }
                                })[PortfolioViewModel::class.java]
                            }
                            PortfolioScreen(model, state.revision, { nav.navigate(Asset(it)) }) {
                                nav.navigate(Transactions)
                            }
                        }
                    }
                    composable<Ventures> { entry ->
                        if (gameId != null) {
                            val model = remember(entry) {
                                ViewModelProvider(entry, viewModelFactory {
                                    initializer { VenturesViewModel(game, session, gameId) }
                                })[VenturesViewModel::class.java]
                            }
                            VenturesScreen(model, state)
                        }
                    }
                    composable<Transactions> {
                        if (gameId != null) TransactionsScreen(state.revision) { offset ->
                            data.transactions(session, gameId, offset = offset)
                        }
                    }
                    composable<Milestones> {
                        MilestonesScreen(
                            latestAccount,
                            onRefresh = refreshProgression,
                        )
                    }
                    composable<Profile> {
                        ProfileScreen(
                            onNavigateToSettings = { nav.navigate(Settings) },
                            onNavigateToMilestones = { nav.navigate(Milestones) },
                            onExit = signOut,
                            authState = latestAuth,
                            progression = latestAccount,
                            onRefreshProgression = refreshProgression,
                        )
                    }
                    composable<Settings> {
                        val soundEffectsEnabled by audio.enabled.collectAsStateWithLifecycle()
                        SettingsScreen(
                            soundEffectsEnabled = soundEffectsEnabled,
                            onSoundEffectsChange = audio::setEnabled,
                            onNavigateBack = { nav.popBackStack() },
                        )
                    }
                    composable<Result> {
                        val result = state.result
                        val selected = state.game
                        if (result != null && selected != null) {
                            GameResultScreen(
                                result = result,
                                maxDays = selected.maxDays,
                                canPlayAgain = state.canStart,
                                onPlayAgain = { nav.navigate(StartGame) },
                                onPortfolio = { nav.navigate(Portfolio) },
                                onMarket = { nav.navigate(Market) },
                                onVentures = { nav.navigate(Ventures) },
                                onProfile = { nav.navigate(Profile) },
                            )
                        }
                    }
                }
            }
        }
    }
    state.report?.let { DailyReportDialog(it, state.result != null, game::dismissReport) }
}

@Composable
private fun GameNavigationBar(destination: NavDestination, finished: Boolean, onNavigate: (Any) -> Unit) {
    NavigationBar {
        NavigationBarItem(
            selected = destination.hasRoute<Home>() || destination.hasRoute<Result>() ||
                destination.hasRoute<StartGame>() || destination.hasRoute<Ventures>(),
            onClick = { onNavigate(if (finished) Result else Home) },
            icon = { Icon(painterResource(R.drawable.ic_home), null) },
            label = { Text(stringResource(R.string.navigation_main)) },
        )
        NavigationBarItem(
            selected = destination.hasRoute<Market>() || destination.hasRoute<Asset>(),
            onClick = { onNavigate(Market) },
            icon = { Icon(painterResource(R.drawable.ic_assets), null) },
            label = { Text(stringResource(R.string.game_market)) },
        )
        NavigationBarItem(
            selected = destination.hasRoute<Portfolio>() || destination.hasRoute<Transactions>(),
            onClick = { onNavigate(Portfolio) },
            icon = { Icon(painterResource(R.drawable.ic_home), null) },
            label = { Text(stringResource(R.string.game_portfolio)) },
        )
        NavigationBarItem(
            selected = destination.hasRoute<Milestones>(),
            onClick = { onNavigate(Milestones) },
            icon = { Icon(painterResource(R.drawable.ic_home), null) },
            label = { Text(stringResource(R.string.navigation_milestones)) },
        )
        NavigationBarItem(
            selected = destination.hasRoute<Profile>() || destination.hasRoute<Settings>(),
            onClick = { onNavigate(Profile) },
            icon = { Icon(painterResource(R.drawable.ic_home), null) },
            label = { Text(stringResource(R.string.game_profile)) },
        )
    }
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

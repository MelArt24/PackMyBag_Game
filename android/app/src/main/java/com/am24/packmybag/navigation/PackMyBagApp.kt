package com.am24.packmybag.navigation

import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.am24.packmybag.domain.AssetCatalogRepository
import com.am24.packmybag.domain.SessionStatus
import kotlinx.coroutines.flow.StateFlow
import com.am24.packmybag.R
import com.am24.packmybag.presentation.progression.AchievementNotificationHost
import com.am24.packmybag.presentation.progression.ProgressionViewModel
import com.am24.packmybag.presentation.MilestonesScreen
import com.am24.packmybag.presentation.ProfileScreen
import com.am24.packmybag.presentation.SettingsScreen
import com.am24.packmybag.presentation.progression.ProgressionUiState
import com.am24.packmybag.presentation.TradingViewModel
import com.am24.packmybag.presentation.InvestmentState
import com.am24.packmybag.presentation.PortfolioScope
import java.math.BigDecimal
import com.am24.packmybag.presentation.auth.AuthUiState
import com.am24.packmybag.presentation.auth.AuthViewModel
import com.am24.packmybag.presentation.auth.RegistrationScreen
import com.am24.packmybag.presentation.auth.SignInScreen
import com.am24.packmybag.presentation.elements.DollarLoadingIndicator
import com.am24.packmybag.presentation.simulation.SimulationStatus
import com.am24.packmybag.presentation.simulation.SimulationViewModel
import com.am24.packmybag.presentation.simulation.simulationProblemText

@Composable
internal fun PackMyBagApp(
    auth: AuthViewModel,
    simulation: SimulationViewModel,
    trading: TradingViewModel,
    investments: InvestmentState,
    catalog: AssetCatalogRepository,
    progression: ProgressionViewModel,
) {
    val session by auth.session.collectAsStateWithLifecycle()
    val ui by auth.ui.collectAsStateWithLifecycle()
    when (session) {
        SessionStatus.Checking -> Box(
            Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            DollarLoadingIndicator()
        }
        SessionStatus.SignedOut -> AuthNavigation(auth, ui)
        SessionStatus.SignedIn -> SimulationGate(simulation, trading, investments, catalog, progression, ui, auth::signOut)
    }
    if (ui.busy) {
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false
            )
        ) {
            DollarLoadingIndicator()
        }
    }
}

@Composable
private fun SimulationGate(
    simulation: SimulationViewModel,
    trading: TradingViewModel,
    investments: InvestmentState,
    catalog: AssetCatalogRepository,
    progression: ProgressionViewModel,
    authState: AuthUiState,
    onSignOut: () -> Unit,
) {
    val sessionId by simulation.session.collectAsStateWithLifecycle()
    val simulationUiState by simulation.state.collectAsStateWithLifecycle()
    val current = simulationUiState?.takeIf { it.sessionId == sessionId }
    val progressionState by progression.state.collectAsStateWithLifecycle()
    key(sessionId) {
        val appNavigation = rememberNavController()
        val setupNavigation = rememberNavController()
        val navController = if (current?.status is SimulationStatus.Active) appNavigation else setupNavigation
        val entry by navController.currentBackStackEntryAsState()
        Box(Modifier.fillMaxSize()) {
            when (val status = current?.status) {
                null, SimulationStatus.Loading -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    DollarLoadingIndicator()
                }
                is SimulationStatus.ReadyToStart -> SimulationSetupNavigation(
                    navController = setupNavigation,
                    setup = status,
                    onStart = { simulation.create(current.sessionId) },
                    state = progressionState.takeIf { it.sessionId == current.sessionId } ?: ProgressionUiState(),
                    authState = authState,
                    onSignOut = onSignOut,
                    onRefresh = { progression.refresh(current.sessionId) },
                )
                is SimulationStatus.Active -> key(status.simulation.id) {
                    SignedInNavigation(
                        PortfolioScope(current.sessionId, status.simulation.id),
                        simulation.session, catalog, trading, investments,
                        status.simulation.cashBalanceUsd, authState, onSignOut, progression, appNavigation,
                    )
                }
                is SimulationStatus.Failed -> Box(
                    Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = simulationProblemText(status.problem),
                            textAlign = TextAlign.Center,
                        )
                        Button(
                            onClick = { simulation.retry(current.sessionId) }
                        ) {
                            Text(stringResource(R.string.simulation_retry))
                        }
                    }
                }
            }
            val id = sessionId
            if (id != null && progressionState.sessionId == id) {
                val openMilestones: (() -> Unit)? =
                    if (entry != null && (current?.status is SimulationStatus.Active || current?.status is SimulationStatus.ReadyToStart)) {
                        { navController.navigate(Milestones) { launchSingleTop = true } }
                    } else null
                AchievementNotificationHost(
                    banner = progressionState.queue.firstOrNull(),
                    onDismiss = { progression.dismiss(id, it) },
                    onMilestones = openMilestones,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }
        }
    }
}


@Composable
private fun SimulationSetupNavigation(
    setup: SimulationStatus.ReadyToStart,
    onStart: () -> Unit,
    navController: NavHostController,
    state: ProgressionUiState,
    authState: AuthUiState,
    onSignOut: () -> Unit,
    onRefresh: () -> Unit,
) {
    val progression by rememberUpdatedState(state)
    val auth by rememberUpdatedState(authState)
    val signOut by rememberUpdatedState(onSignOut)
    val refresh by rememberUpdatedState(onRefresh)
    val entry by navController.currentBackStackEntryAsState()
    Scaffold(bottomBar = {
        if (entry?.destination?.hasRoute<Profile>() == true) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                setup.problem?.let { Text(simulationProblemText(it)) }
                Button(onClick = onStart, enabled = !setup.submitting) {
                    Text(stringResource(R.string.start_game))
                }
            }
        }
    }) { padding ->
        NavHost(navController, startDestination = Profile, modifier = Modifier.padding(padding)) {
            composable<Profile> {
                LaunchedEffect(Unit) {
                    if (progression.profile == null || progression.profileProblem != null) refresh()
                }
                ProfileScreen(
                    onNavigateToSettings = { navController.navigate(Settings) },
                    onExit = { signOut() },
                    authState = auth,
                    progression = progression,
                    onRefreshProgression = { refresh() },
                )
            }
            composable<Settings> { SettingsScreen(onNavigateBack = { navController.popBackStack() }) }
            composable<Milestones> {
                LaunchedEffect(Unit) {
                    if (progression.catalog == null || progression.catalogProblem != null) refresh()
                }
                MilestonesScreen(progression, onRefresh = { refresh() })
            }
        }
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

@Composable
private fun SignedInNavigation(
    owner: PortfolioScope,
    session: StateFlow<String?>,
    catalog: AssetCatalogRepository,
    trading: TradingViewModel,
    investments: InvestmentState,
    cashBalance: BigDecimal,
    authState: AuthUiState,
    onSignOut: () -> Unit,
    progression: ProgressionViewModel,
    navController: NavHostController,
) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination

    fun navigateTo(route: Any) {
        navController.navigate(route) {
            popUpTo<Main> { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        bottomBar = {
            if (destination != null) {
                BottomNavigationBar(destination, onNavigate = ::navigateTo)
            }
        }
    ) { padding ->
        AppNavigation(
            navController = navController,
            owner = owner,
            session = session,
            catalog = catalog,
            trading = trading,
            investments = investments,
            cashBalance = cashBalance,
            onNavigate = ::navigateTo,
            authState = authState,
            onSignOut = onSignOut,
            progression = progression,
            modifier = Modifier.padding(padding)
        )
    }
}

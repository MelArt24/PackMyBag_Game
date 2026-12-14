package com.am24.packmybag

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.am24.packmybag.data.progression.ProgressionApi
import com.am24.packmybag.presentation.progression.ProgressionViewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.am24.packmybag.data.simulation.SimulationRepositoryImpl
import com.am24.packmybag.data.history.HistoricalDataApi
import com.am24.packmybag.data.portfolio.PortfolioApi
import com.am24.packmybag.data.trading.TradingApi
import com.am24.packmybag.presentation.TradingViewModel
import com.am24.packmybag.presentation.PortfolioViewModel
import com.am24.packmybag.presentation.auth.AuthViewModel
import com.am24.packmybag.presentation.simulation.SimulationViewModel
import com.am24.packmybag.navigation.PackMyBagApp
import com.am24.packmybag.ui.theme.PackMyBagTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val dependencies get() = application as PackMyBagApplication
    private val authRepository get() = dependencies.authRepository

    private val authViewModel: AuthViewModel by viewModels {
        viewModelFactory {
            initializer { AuthViewModel(authRepository) }
        }
    }
    private val progressionViewModel: ProgressionViewModel by viewModels {
        viewModelFactory {
            initializer {
                ProgressionViewModel(
                    authRepository.authenticatedSessionId,
                    ProgressionApi(dependencies.api.http, authRepository),
                )
            }
        }
    }
    private val simulationViewModel: SimulationViewModel by viewModels {
        viewModelFactory {
            initializer {
                SimulationViewModel(
                    authRepository.authenticatedSessionId,
                    SimulationRepositoryImpl(dependencies.api.http, authRepository),
                    onCreated = { progressionViewModel.refresh(it, afterMutation = true) },
                )
            }
        }
    }
    private val portfolioViewModel: PortfolioViewModel by viewModels {
        viewModelFactory {
            initializer {
                PortfolioViewModel(
                    simulationViewModel,
                    PortfolioApi(dependencies.api.http, authRepository),
                    HistoricalDataApi(dependencies.api.http, authRepository),
                )
            }
        }
    }
    private val tradingViewModel: TradingViewModel by viewModels {
        viewModelFactory {
            initializer {
                TradingViewModel(
                    simulationViewModel,
                    TradingApi(dependencies.api.http, authRepository),
                    portfolioViewModel.investments,
                    onTradeSuccess = { progressionViewModel.refresh(it, afterMutation = true) },
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            ProcessLifecycleOwner.get().lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                progressionViewModel.pollWhileForeground()
            }
        }
        setContent {
            PackMyBagTheme {
                PackMyBagApp(
                    authViewModel, simulationViewModel, tradingViewModel, portfolioViewModel.investments,
                    dependencies.assetCatalog, progressionViewModel,
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        authViewModel.resumeSession()
    }
}

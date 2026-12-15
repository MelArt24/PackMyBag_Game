package com.am24.packmybag

import android.media.AudioManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.am24.packmybag.data.game.GameRepository
import com.am24.packmybag.data.progression.ProgressionApi
import com.am24.packmybag.navigation.PackMyBagApp
import com.am24.packmybag.presentation.auth.AuthViewModel
import com.am24.packmybag.presentation.game.GameViewModel
import com.am24.packmybag.presentation.progression.ProgressionViewModel
import com.am24.packmybag.ui.theme.PackMyBagTheme

class MainActivity : ComponentActivity() {
    private val dependencies get() = application as PackMyBagApplication
    private val authRepository get() = dependencies.authRepository

    private val authViewModel: AuthViewModel by viewModels {
        viewModelFactory { initializer { AuthViewModel(authRepository) } }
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

    private val gameViewModel: GameViewModel by viewModels {
        viewModelFactory {
            initializer {
                GameViewModel(
                    authRepository.authenticatedSessionId,
                    GameRepository(dependencies.api.http, authRepository),
                    onGameChanged = { progressionViewModel.refresh(it, afterMutation = true) },
                    onOperationAward = progressionViewModel::recordOperationAward,
                    playSounds = dependencies.gameAudio::play,
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        volumeControlStream = AudioManager.STREAM_MUSIC
        lifecycle.addObserver(dependencies.gameAudio)
        setContent {
            PackMyBagTheme {
                PackMyBagApp(authViewModel, gameViewModel, progressionViewModel, dependencies.gameAudio)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        authViewModel.resumeSession()
    }
}

package com.am24.packmybag.presentation.game

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.am24.packmybag.presentation.elements.DollarLoadingIndicator
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.am24.packmybag.R
import com.am24.packmybag.data.game.GameApiException
import com.am24.packmybag.domain.AuthException
import kotlinx.coroutines.ensureActive

@Composable
internal fun GamePage(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content,
    )
}

@Composable
internal fun <T : Any> GameDataPage(revision: Int, load: suspend () -> T, content: @Composable (T) -> Unit) {
    GameDataContent(revision, load) { data -> GamePage { content(data) } }
}

@Composable
internal fun <T : Any> GameDataContent(revision: Int, load: suspend () -> T, content: @Composable (T) -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var value by remember(revision, attempt) { mutableStateOf<T?>(null) }
    var error by remember(revision, attempt) { mutableStateOf<String?>(null) }
    LaunchedEffect(revision, attempt) {
        try {
            val loaded = load()
            coroutineContext.ensureActive()
            value = loaded
        } catch (failure: GameApiException) {
            error = failure.code ?: ""
        } catch (_: AuthException) {
            error = ""
        }
    }
    val data = value
    val problem = error
    if (data != null) {
        content(data)
    } else {
        GamePage {
            if (problem != null) {
                Text(when (problem) {
                    "STALE_GAME_STATE" -> stringResource(R.string.game_stale_state)
                    "" -> stringResource(R.string.market_load_failed)
                    else -> problem
                })
                Button(onClick = { attempt++ }) { Text(stringResource(R.string.market_retry)) }
            } else {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    DollarLoadingIndicator()
                }
            }
        }
    }
}

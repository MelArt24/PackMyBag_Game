package com.am24.packmybag.presentation.game

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.am24.packmybag.R
import com.am24.packmybag.data.game.DailyReport
import com.am24.packmybag.data.game.GameApiException
import com.am24.packmybag.domain.AuthException
import java.math.BigDecimal
import kotlinx.coroutines.ensureActive

@Composable
internal fun GamePage(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
internal fun StartGameScreen(enabled: Boolean, onStart: () -> Unit, onProfile: () -> Unit) {
    GamePage {
        Text(stringResource(R.string.start_game), style = MaterialTheme.typography.headlineMedium)
        Button(onClick = onStart, enabled = enabled) { Text("Play") }
        TextButton(onClick = onProfile) { Text("Profile") }
    }
}

@Composable
internal fun DailyReportDialog(report: DailyReport, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Daily Report · Day ${report.completedDay}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Market ${report.marketTrend}")
                report.equityUsd?.let { Text("Equity ${it.toPlainString()} USD") }
                report.equityChangeUsd?.let { Text("Equity change ${it.toPlainString()} USD") }
                if (report.difficultyChanged == true) report.currentDifficulty?.let { Text("Difficulty $it") }
                report.event?.let { event ->
                    Text(event.eventType.replace('_', ' '))
                    listOfNotNull(event.targetTicker, event.targetSector,
                        event.cashLossUsd?.let { "${it.toPlainString()} USD cash loss" },
                        event.effectRate?.movePointRight(2)?.stripTrailingZeros()?.toPlainString()?.let { "$it%" },
                    ).takeIf { it.isNotEmpty() }?.let { Text(it.joinToString(" · ")) }
                }
                report.startupOutcomes.forEach {
                    Text("${it.investment.name} · ${it.outcome} · ${it.payoutUsd.toPlainString()} USD")
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Continue") } },
    )
}

@Composable
internal fun <T : Any> GameDataPage(revision: Int, load: suspend () -> T, content: @Composable (T) -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var value by remember(revision, attempt) { mutableStateOf<T?>(null) }
    var error by remember(revision, attempt) { mutableStateOf<String?>(null) }
    LaunchedEffect(revision, attempt) {
        try {
            val loaded = load()
            coroutineContext.ensureActive()
            value = loaded
        } catch (failure: GameApiException) {
            error = failure.code ?: "Could not load game data."
        } catch (_: AuthException) {
            error = "Could not load game data."
        }
    }
    GamePage {
        val data = value
        val problem = error
        when {
            data != null -> content(data)
            problem != null -> {
                Text(problem)
                Button(onClick = { attempt++ }) { Text("Retry") }
            }
            else -> CircularProgressIndicator()
        }
    }
}

@Composable
internal fun DecimalOrder(
    label: String,
    enabled: Boolean,
    action: String,
    secondAction: String? = null,
    onSubmit: (BigDecimal, Boolean) -> Unit,
) {
    var input by remember { mutableStateOf("") }
    val amount = input.toBigDecimalOrNull()?.takeIf { it.signum() > 0 && input.matches(plainDecimal) }
    OutlinedTextField(value = input, onValueChange = { input = it }, label = { Text(label) }, singleLine = true)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { amount?.let { onSubmit(it, false) } }, enabled = enabled && amount != null) { Text(action) }
        if (secondAction != null) {
            Button(onClick = { amount?.let { onSubmit(it, true) } }, enabled = enabled && amount != null) { Text(secondAction) }
        }
    }
}

private val plainDecimal = Regex("[0-9]+(?:\\.[0-9]+)?")

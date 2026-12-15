package com.am24.packmybag.presentation.progression

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.am24.packmybag.R
import com.am24.packmybag.domain.ProgressionProblem
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay

@DrawableRes
internal fun achievementIcon(key: String): Int = when (key) {
    "achievement_account_opened", "achievement_portfolio_builder" -> R.drawable.ic_assets
    "achievement_long_view", "achievement_active_trader", "achievement_into_the_green",
    "achievement_bull_rider", "achievement_market_master" -> R.drawable.ic_stocks
    "achievement_first_steps", "achievement_first_sale" -> R.drawable.ic_currencies
    "achievement_diversified" -> R.drawable.ic_etf
    "achievement_market_veteran", "achievement_long_term_investor" -> R.drawable.ic_metals
    "achievement_patient_investor" -> R.drawable.ic_achievement_time
    "achievement_reality_check" -> R.drawable.ic_achievement_check
    else -> R.drawable.ic_achievement_award
}

internal fun achievementColor(value: String?): Long? =
    value?.takeIf { HEX_COLOR.matches(it) }?.substring(1)?.toLong(16)?.or(0xFF000000)

private val HEX_COLOR = Regex("#[0-9a-fA-F]{6}")

@StringRes
internal fun ProgressionProblem.message(): Int = when (this) {
    ProgressionProblem.Connection -> R.string.progression_connection
    ProgressionProblem.SessionExpired -> R.string.progression_session_expired
    ProgressionProblem.MissingProfile -> R.string.progression_missing_profile
    ProgressionProblem.Service -> R.string.progression_service
}

@Composable
internal fun ProgressionStatus(loading: Boolean, problem: ProgressionProblem?, onRetry: () -> Unit) {
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (problem != null) {
        Text(stringResource(problem.message()), color = MaterialTheme.colorScheme.error)
    }
    TextButton(onClick = onRetry, enabled = !loading) {
        Text(stringResource(if (problem == null) R.string.progression_refresh else R.string.progression_retry))
    }
}

@Composable
internal fun AchievementNotificationHost(
    banner: ProgressionBanner?,
    onDismiss: (ProgressionBanner) -> Unit,
    onMilestones: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val dismiss by rememberUpdatedState(onDismiss)
    if (banner == null) return
    key(banner) {
        var visible by remember { mutableStateOf(false) }
        LaunchedEffect(lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                visible = true
                delay(4_000)
                dismiss(banner)
                awaitCancellation()
            }
        }
        AnimatedVisibility(visible, modifier, enter = slideInVertically { -it }) {
            val achievement = (banner as? ProgressionBanner.Unlock)?.achievement
            val accent = achievementColor(achievement?.unlockedColor)?.let { Color(it) }
                ?: MaterialTheme.colorScheme.primary
            val content: @Composable () -> Unit = {
                Row(
                    Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        painterResource(achievement?.let { achievementIcon(it.iconKey) } ?: R.drawable.ic_stocks),
                        contentDescription = null, tint = accent, modifier = Modifier.size(32.dp),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            stringResource(if (achievement == null) R.string.progression_level_up else R.string.progression_unlocked_banner),
                            color = accent, style = MaterialTheme.typography.labelMedium,
                        )
                        Text(
                            achievement?.name ?: stringResource(R.string.progression_level, (banner as ProgressionBanner.LevelUp).level),
                            style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        if (achievement != null) {
                            Text(achievement.description, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Text(stringResource(R.string.achievement_xp, achievement.xpReward), color = accent)
                        }
                    }
                }
            }
            val cardModifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)
            if (achievement != null && onMilestones != null) {
                ElevatedCard(onClick = onMilestones, modifier = cardModifier, content = { content() })
            } else {
                ElevatedCard(modifier = cardModifier, content = { content() })
            }
        }
    }
}

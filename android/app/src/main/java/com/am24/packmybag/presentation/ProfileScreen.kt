package com.am24.packmybag.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.am24.packmybag.R
import com.am24.packmybag.presentation.progression.ProgressionStatus
import com.am24.packmybag.presentation.progression.ProgressionUiState
import com.am24.packmybag.presentation.auth.AuthUiState
import com.am24.packmybag.ui.theme.CodaFontFamily
import com.am24.packmybag.ui.theme.PackMyBagTheme
import com.am24.packmybag.ui.theme.lightBlue
import java.text.NumberFormat
import java.util.Locale

@Composable
internal fun ProfileScreen(
    onNavigateToSettings: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
    authState: AuthUiState = AuthUiState(),
    progression: ProgressionUiState = ProgressionUiState(),
    onRefreshProgression: () -> Unit = {},
    onNavigateToMilestones: () -> Unit = {},
) {
    val account = progression.profile
    val level = progression.progression
    val percent = remember { NumberFormat.getPercentInstance().apply { maximumFractionDigits = 1 } }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        if (account != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .background(
                            Color(0xFF202B33),
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_profile_avatar),
                        contentDescription = null,
                        tint = lightBlue,
                        modifier = Modifier.size(36.dp)
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        account.nickname,
                        fontFamily = CodaFontFamily,
                        fontSize = 26.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        account.email,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        if (level != null) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(stringResource(R.string.progression_level, level.level))
                Text(stringResource(R.string.progression_total_xp, level.totalXp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(16.dp)
                            .semantics {
                            progressBarRangeInfo = ProgressBarRangeInfo(
                                level.levelProgress.toFloat(), 0f..1f
                            )
                        }
                    ) {
                        val radius = 24.dp.toPx()
                        val start = Offset(radius, size.height / 2)
                        val end = Offset(size.width - radius, size.height / 2)
                        drawLine(Color(0xFF343C46), start, end,
                            strokeWidth = size.height, cap = StrokeCap.Round)
                        if (level.levelProgress > 0) {
                            drawLine(lightBlue, start,
                                Offset(start.x + (end.x - start.x) * level.levelProgress.toFloat(), start.y),
                                strokeWidth = size.height, cap = StrokeCap.Round)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        LevelCircle(level.level, true)
                        LevelCircle(level.level + 1, false)
                    }
                }
                Text(
                    text = percent.format(level.levelProgress),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .background(Color(0xFF232B33), RoundedCornerShape(50))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
                Text(stringResource(R.string.progression_xp_remaining, level.xpToNextLevel, level.level + 1))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ProgressionStatus(progression.refreshing, progression.profileProblem, onRefreshProgression)
            OutlinedButton(
                onClick = onNavigateToMilestones,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) {
                Text(stringResource(R.string.achievements_title))
            }
            OutlinedButton(
                onClick = onNavigateToSettings,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, Color(0xFF3A4653)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
            ) {
                Icon(painterResource(R.drawable.ic_profile_settings), contentDescription = null)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.profile_settings))
            }
            TextButton(
                onClick = onExit,
                enabled = !authState.busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFE59A9F))
            ) {
                Text(stringResource(R.string.profile_exit))
            }
            AuthFeedback(authState)
        }
    }
}

@Composable
private fun LevelCircle(level: Long, current: Boolean) {
    val label = stringResource(if (current) R.string.progression_current_level else R.string.progression_next_level, level)
    Box(
        modifier = Modifier.size(48.dp)
            .semantics { contentDescription = label }
            .background(if (current) Color(0xFF17343C) else Color(0xFF20252C), CircleShape)
            .border(1.5.dp, if (current) lightBlue else Color(0xFF66717D), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            level.toString(),
            fontWeight = FontWeight.SemiBold,
            color = if (current) lightBlue else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF121212)
@Composable
private fun ProfileScreenPreview() {
    PackMyBagTheme { ProfileScreen(onNavigateToSettings = { }, onExit = { }) }
}

package com.am24.packmybag.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.am24.packmybag.R
import com.am24.packmybag.domain.Achievement
import com.am24.packmybag.presentation.progression.ProgressionStatus
import com.am24.packmybag.presentation.progression.ProgressionUiState
import com.am24.packmybag.presentation.progression.achievementColor
import com.am24.packmybag.presentation.progression.achievementIcon
import com.am24.packmybag.ui.theme.CodaFontFamily
import com.am24.packmybag.ui.theme.PackMyBagTheme
import com.am24.packmybag.ui.theme.lightBlue
import com.am24.packmybag.ui.theme.unlockedGrey

@Composable
internal fun MilestonesScreen(
    state: ProgressionUiState = ProgressionUiState(),
    onRefresh: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val catalog = state.catalog
    val unlockedCount = catalog?.count { it.isUnlocked }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.achievements_title),
                    modifier = Modifier.weight(1f),
                    fontFamily = CodaFontFamily,
                    fontSize = 28.sp,
                    color = Color(0xFFF0F1F2)
                )
                if (catalog != null && unlockedCount != null) {
                    Text(
                        text = stringResource(R.string.achievements_count, unlockedCount, catalog.size),
                        fontSize = 18.sp,
                        color = Color(0xFF9CA3AD),
                    )
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                state.progression?.let { progress ->
                    Text(stringResource(R.string.progression_level, progress.level))
                    Text(stringResource(R.string.progression_total_xp, progress.totalXp))
                    LinearProgressIndicator(
                        progress = { progress.levelProgress.toFloat() },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        color = lightBlue,
                    )
                    Text(stringResource(R.string.progression_level_xp, progress.xpIntoLevel, progress.xpRequiredForLevel))
                }
                ProgressionStatus(state.refreshing, state.catalogProblem ?: state.profileProblem, onRefresh)
                if (catalog?.isEmpty() == true) Text(stringResource(R.string.progression_empty_catalog))
            }
        }
        items(catalog.orEmpty(), key = { it.code }) { achievement ->
            AchievementCard(achievement)
        }
    }
}

@Composable
private fun AchievementCard(achievement: Achievement) {
    val accent = if (achievement.isUnlocked) {
        achievementColor(achievement.unlockedColor)?.let { Color(it) } ?: MaterialTheme.colorScheme.primary
    } else unlockedGrey
    var showDetails by rememberSaveable { mutableStateOf(false) }
    Card(
        onClick = { showDetails = true },
        modifier = Modifier.fillMaxWidth().height(320.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (achievement.isUnlocked) Color(0xFF17231E) else Color(0xFF1B1E23)
        ),
        border = BorderStroke(1.dp, if (achievement.isUnlocked) Color(0xFF304C3D) else Color(0xFF30343B))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = 12.dp,
                    vertical = 20.dp
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .border(
                        1.dp,
                        accent.copy(alpha = 0.35f),
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .background(
                            accent.copy(alpha = 0.12f),
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(achievementIcon(achievement.iconKey)),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
            Text(
                achievement.name,
                fontFamily = CodaFontFamily,
                fontSize = 18.sp,
                lineHeight = 23.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                achievement.description,
                modifier = Modifier.weight(1f),
                overflow = TextOverflow.Ellipsis,
                fontSize = 12.sp,
                lineHeight = 19.sp,
                textAlign = TextAlign.Center,
                color = Color.White,
            )
            Text(stringResource(R.string.achievement_xp, achievement.xpReward), color = accent)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (!achievement.isUnlocked) {
                    Icon(painterResource(R.drawable.ic_achievement_lock), null, Modifier.size(16.dp), tint = accent)
                }
                Text(
                    stringResource(if (achievement.isUnlocked) R.string.progression_unlocked else R.string.achievement_locked),
                    color = accent,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
    if (showDetails) {
        AlertDialog(
            onDismissRequest = { showDetails = false },
            title = { Text(achievement.name, fontFamily = CodaFontFamily) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(achievement.description, color = Color.White)
                    Text(stringResource(R.string.achievement_xp, achievement.xpReward), color = accent)
                }
            },
            confirmButton = {
                TextButton(onClick = { showDetails = false }) {
                    Text(stringResource(R.string.achievement_details_close))
                }
            },
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF121212)
@Composable
private fun MilestonesScreenPreview() {
    PackMyBagTheme { MilestonesScreen() }
}


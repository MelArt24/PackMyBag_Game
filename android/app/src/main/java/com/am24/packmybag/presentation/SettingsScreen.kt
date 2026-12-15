package com.am24.packmybag.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.am24.packmybag.R
import com.am24.packmybag.presentation.elements.GameTitle
import com.am24.packmybag.presentation.elements.gameShape

@Composable
fun SettingsScreen(
    soundEffectsEnabled: Boolean,
    onSoundEffectsChange: (Boolean) -> Unit,
    onNavigateBack: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        GameTitle(stringResource(R.string.profile_settings))
        Row(
            modifier = Modifier
                .toggleable(soundEffectsEnabled, role = Role.Switch, onValueChange = onSoundEffectsChange)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.settings_sound_effects))
            Switch(checked = soundEffectsEnabled, onCheckedChange = null)
        }
        Button(onClick = onNavigateBack, shape = gameShape) {
            Text(stringResource(R.string.game_back))
        }
    }
}

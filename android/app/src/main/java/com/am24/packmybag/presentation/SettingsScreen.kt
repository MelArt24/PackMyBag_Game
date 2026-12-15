package com.am24.packmybag.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.am24.packmybag.R
import com.am24.packmybag.presentation.elements.GameTitle
import com.am24.packmybag.presentation.elements.gameShape

@Composable
fun SettingsScreen(
    onNavigateBack: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        GameTitle(stringResource(R.string.profile_settings))
        Button(onClick = onNavigateBack, shape = gameShape) {
            Text(stringResource(R.string.game_back))
        }
    }
}

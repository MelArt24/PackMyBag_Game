package com.am24.packmybag.presentation.simulation

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.am24.packmybag.R
import com.am24.packmybag.domain.SimulationProblem

@Composable
internal fun simulationProblemText(problem: SimulationProblem): String = stringResource(
    when (problem) {
        SimulationProblem.Connection -> R.string.simulation_connection_error
        SimulationProblem.Service -> R.string.simulation_service_error
        SimulationProblem.Conflict -> R.string.simulation_conflict_error
    },
)

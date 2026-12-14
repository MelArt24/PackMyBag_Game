package com.am24.packmybag.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.am24.packmybag.R
import com.am24.packmybag.domain.AssetCatalogProblem
import java.math.BigDecimal

internal fun formatUsd(value: BigDecimal): String {
    val amount = value.stripTrailingZeros()
    return "$" + amount.setScale(maxOf(2, amount.scale())).toPlainString()
}

@Composable
internal fun AssetLoadError(problem: AssetCatalogProblem, onRetry: () -> Unit) {
    Column {
        Text(
            stringResource(when (problem) {
                AssetCatalogProblem.Connection -> R.string.asset_catalog_connection_error
                AssetCatalogProblem.SessionExpired -> R.string.asset_catalog_session_expired
                AssetCatalogProblem.Service -> R.string.asset_catalog_error
            }),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (problem != AssetCatalogProblem.SessionExpired) {
            TextButton(onClick = onRetry) { Text(stringResource(R.string.simulation_retry)) }
        }
    }
}

package com.am24.packmybag.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.am24.packmybag.domain.AssetCatalogException
import com.am24.packmybag.domain.AssetCatalogProblem
import com.am24.packmybag.domain.AssetCatalogRepository
import com.am24.packmybag.domain.CatalogAsset
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

internal sealed interface AssetLoad<out T> {
    data object Loading : AssetLoad<Nothing>
    data class Ready<T>(val value: T) : AssetLoad<T>
    data class Failed(val problem: AssetCatalogProblem) : AssetLoad<Nothing>
}

internal class AssetDetailsViewModel(
    sessionId: String,
    session: StateFlow<String?>,
    id: UUID,
    repository: AssetCatalogRepository,
    scope: CoroutineScope? = null,
) : ViewModel() {
    private val retries = MutableStateFlow(0)

    val state: StateFlow<AssetLoad<CatalogAsset?>> =
        loadAssetData(retries, session, sessionId) { repository.find(sessionId, id) }
            .stateIn(scope ?: viewModelScope, SharingStarted.Eagerly, AssetLoad.Loading)

    fun retry() = retries.update { it + 1 }
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun <T> loadAssetData(
    retries: StateFlow<Int>,
    session: StateFlow<String?>,
    sessionId: String,
    load: suspend () -> T,
) =
    combine(retries, session) { _, active -> active == sessionId }.flatMapLatest { authenticated ->
        flow<AssetLoad<T>> {
            if (!authenticated) {
                emit(AssetLoad.Failed(AssetCatalogProblem.SessionExpired))
                return@flow
            }
            emit(AssetLoad.Loading)
            val value = try {
                load()
            } catch (failure: AssetCatalogException) {
                emit(AssetLoad.Failed(failure.problem))
                return@flow
            }
            emit(AssetLoad.Ready(value))
        }
    }

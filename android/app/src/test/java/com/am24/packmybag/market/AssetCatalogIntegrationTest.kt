package com.am24.packmybag.market

import com.am24.packmybag.data.market.decodeAsset
import com.am24.packmybag.data.market.decodeAssetList
import com.am24.packmybag.domain.AssetCatalogException
import com.am24.packmybag.domain.AssetCatalogProblem
import com.am24.packmybag.domain.AssetCatalogRepository
import com.am24.packmybag.domain.CatalogAsset
import com.am24.packmybag.presentation.AssetDetailsViewModel
import com.am24.packmybag.presentation.AssetLoad
import java.math.BigDecimal
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AssetCatalogIntegrationTest {
    private val id = UUID.fromString("b69b101c-c53c-459d-89a6-eea3ce97a7de")
    private val asset = CatalogAsset(
        id, "STOCK", "AAPL", "Apple Inc.", "NASDAQ", "USD", "share", BigDecimal("0.000000000001")
    )
    private val assetJson = """
        {"id":"$id","typeCode":"STOCK","ticker":"AAPL","name":"Apple Inc.",
         "marketCode":"NASDAQ","quoteCurrency":"USD","unit":"share","quantityStep":"0.000000000001"}
    """.trimIndent()

    @Test
    fun mapsMetadataAndPreservesExactDecimalStep() {
        assertEquals(asset, decodeAsset(assetJson))
        assertEquals(listOf(asset), decodeAssetList("[$assetJson]"))
        val precise = "1234567890123456.123456789012"
        assertEquals(BigDecimal(precise), decodeAsset(assetJson.replace("0.000000000001", precise)).quantityStep)
        assertThrows(AssetCatalogException::class.java) {
            decodeAsset(assetJson.replace("0.000000000001", "1e-12"))
        }
    }

    @Test
    fun missingAssetReturnsReadyWithoutData() = scenario {
        val model = AssetDetailsViewModel("session", MutableStateFlow("session"), id, FakeCatalog(), this)
        assertEquals(AssetLoad.Ready(null), model.state.first { it is AssetLoad.Ready })
    }

    @Test
    fun exposesLoadingAndErrorAndCanRetryThenClearsOnLogout() = scenario {
        val responses = Channel<Result<CatalogAsset?>>()
        val repository = FakeCatalog(find = { responses.receive().getOrThrow() })
        val session = MutableStateFlow<String?>("session")
        val model = AssetDetailsViewModel("session", session, id, repository, this)
        assertEquals(AssetLoad.Loading, model.state.value)
        responses.send(Result.failure(AssetCatalogException(AssetCatalogProblem.Connection)))
        model.state.first { it == AssetLoad.Failed(AssetCatalogProblem.Connection) }

        model.retry()
        model.state.first { it == AssetLoad.Loading }
        responses.send(Result.success(asset))
        model.state.first { it == AssetLoad.Ready(asset) }

        session.value = null
        model.state.first { it == AssetLoad.Failed(AssetCatalogProblem.SessionExpired) }
        assertEquals(listOf(id, id), repository.detailRequests)
    }

    private fun scenario(test: suspend CoroutineScope.() -> Unit) {
        runBlocking {
            withTimeout(5_000) {
                val job = Job(coroutineContext[Job])
                try {
                    CoroutineScope(coroutineContext + job).test()
                } finally {
                    job.cancelAndJoin()
                }
            }
        }
    }

    private class FakeCatalog(
        private val find: suspend (UUID) -> CatalogAsset? = { null },
    ) : AssetCatalogRepository {
        val detailRequests = mutableListOf<UUID>()

        override suspend fun list(sessionId: String, type: String?, search: String?): List<CatalogAsset> =
            error("Unexpected catalog list request")

        override suspend fun find(sessionId: String, id: UUID): CatalogAsset? {
            assertEquals("session", sessionId)
            detailRequests += id
            return find(id)
        }
    }
}

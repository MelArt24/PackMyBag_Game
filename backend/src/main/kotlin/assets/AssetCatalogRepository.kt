package com.am24.assets

import java.math.BigDecimal
import java.util.UUID

internal data class CatalogAsset(
    val id: UUID,
    val typeCode: String,
    val ticker: String,
    val name: String,
    val marketCode: String,
    val quoteCurrency: String,
    val unit: String,
    val quantityStep: BigDecimal,
)

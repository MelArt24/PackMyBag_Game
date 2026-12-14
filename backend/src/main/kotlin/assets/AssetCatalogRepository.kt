package com.am24.assets

import java.math.BigDecimal
import java.sql.Connection
import java.sql.ResultSet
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

private const val ACTIVE_ASSETS = """
    SELECT id, type_code, ticker, name, market_code, quote_currency, unit, quantity_step
    FROM assets
    WHERE is_active
"""

internal fun Connection.findActiveAsset(id: UUID, lockForTrade: Boolean = false): CatalogAsset? {
    val lock = if (lockForTrade) " FOR SHARE" else ""
    return prepareStatement("$ACTIVE_ASSETS AND id = ?$lock").use { statement ->
        statement.setObject(1, id)
        statement.executeQuery().use { rows -> if (rows.next()) rows.readAsset() else null }
    }
}

private fun ResultSet.readAsset() = CatalogAsset(
    id = getObject("id", UUID::class.java),
    typeCode = getString("type_code"),
    ticker = getString("ticker"),
    name = getString("name"),
    marketCode = getString("market_code"),
    quoteCurrency = getString("quote_currency"),
    unit = getString("unit"),
    quantityStep = getBigDecimal("quantity_step"),
)

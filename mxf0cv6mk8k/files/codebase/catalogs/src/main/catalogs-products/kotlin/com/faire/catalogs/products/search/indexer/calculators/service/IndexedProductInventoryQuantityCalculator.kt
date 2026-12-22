package com.faire.catalogs.products.search.indexer.calculators.service

import com.faire.catalogs.inventory.api.CombinedInventoryQuantityReader
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.products.search.schemas.service.IndexableUpdateProduct
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.sumOrNullIfAllUntracked
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Calculates the total number of on-hand and available units across the product's non-deleted options.
 *
 * For each metric:
 * - If all options have untracked quantities, the value is null.
 * - Otherwise, the value is the sum of all tracked option quantities.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductInventoryQuantityCalculator @Inject constructor(
    private val combinedInventoryQuantityReader: CombinedInventoryQuantityReader,
) : IndexedProductStateCalculator {
    override fun calculate(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
    ): IndexableUpdateProduct {
        val productOptions = dbProduct.getNonDeletedOptions()
        val quantitiesByOption = combinedInventoryQuantityReader.getCombinedQuantitiesInSession(
            session = session,
            productOptionTokens = productOptions.mapTo(mutableSetOf()) { it.token },
        )

        return InventoryQuantityUpdateProduct(
            token = dbProduct.token.id,
            totalOnHandQuantity = productOptions.map { option ->
                quantitiesByOption[option.token]?.onHand ?: InventoryQuantity.Untracked
            }.sumOrNullIfAllUntracked(),
            totalAvailableQuantity = productOptions.map { option ->
                quantitiesByOption[option.token]?.available ?: InventoryQuantity.Untracked
            }.sumOrNullIfAllUntracked(),
        )
    }
}

internal data class InventoryQuantityUpdateProduct(
    override val token: String,
    val totalOnHandQuantity: Long?,
    val totalAvailableQuantity: Long?,
) : IndexableUpdateProduct(token) {
    override fun getFieldsToUpdate(): Map<String, Any?> = mapOf(
        IndexedProduct::totalOnHandQuantity.name to totalOnHandQuantity,
        IndexedProduct::totalAvailableQuantity.name to totalAvailableQuantity,
    )
}

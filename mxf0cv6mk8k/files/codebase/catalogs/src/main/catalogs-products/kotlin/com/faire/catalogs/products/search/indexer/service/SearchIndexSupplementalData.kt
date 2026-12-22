package com.faire.catalogs.products.search.indexer.service

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.products.inventory.InventoryQuantity

/**
 * Data that indexing a product from its write result needs but the `Product` wire proto does not cleanly
 * represent: what the [IndexedProduct][com.faire.catalogs.products.search.schemas.service.IndexedProduct] builder reads,
 * and whether the product belongs in the index at all.
 *
 * Populated inside the ProductManager write transaction from entities already in the session —
 * names from in-memory entities, option inventory via InventoryQuantityReader.
 *
 * @property isSearchable the [SearchableIndexedProductCalculator] verdict as of the write. When false, the
 *   product does not belong in the index: its document should be deleted rather than built and written.
 */
internal data class SearchIndexSupplementalData(
    val untranslatedProductName: String,
    val optionData: Map<Token<PRODUCT_OPTION>, OptionData>,
    val isSearchable: Boolean,
) {
    internal data class OptionData(
        val untranslatedName: String,
        val onHandQuantity: InventoryQuantity,
        val availableQuantity: InventoryQuantity,
    )
}
